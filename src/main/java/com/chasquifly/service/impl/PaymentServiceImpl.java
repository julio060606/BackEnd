package com.chasquifly.service.impl;

import com.chasquifly.client.stripe.StripeClient;
import com.chasquifly.config.StripeConfig;
import com.chasquifly.dto.alert.NotificationResponseDto;
import com.chasquifly.dto.payment.CheckoutSessionResponseDto;
import com.chasquifly.dto.payment.ConfirmTrackingPaymentRequest;
import com.chasquifly.dto.payment.CreateTrackingCheckoutRequest;
import com.chasquifly.dto.payment.PaymentResponseDto;
import com.chasquifly.exception.BadRequestException;
import com.chasquifly.exception.ResourceNotFoundException;
import com.chasquifly.model.Flight;
import com.chasquifly.model.Payment;
import com.chasquifly.model.User;
import com.chasquifly.model.UserTrip;
import com.chasquifly.repository.FlightRepository;
import com.chasquifly.repository.PaymentRepository;
import com.chasquifly.repository.UserRepository;
import com.chasquifly.repository.UserTripRepository;
import com.chasquifly.service.NotificationService;
import com.chasquifly.service.PaymentService;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Servicio de pagos para adquirir el servicio de seguimiento personalizado ($5.00 USD) vía Stripe.
 * Soporta tanto pasarela Stripe real (Checkout Sessions + Webhook) como flujo simulado completo.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentServiceImpl implements PaymentService {

    private final PaymentRepository paymentRepository;
    private final UserTripRepository userTripRepository;
    private final UserRepository userRepository;
    private final FlightRepository flightRepository;
    private final StripeClient stripeClient;
    private final StripeConfig stripeConfig;
    private final NotificationService notificationService;

    @Override
    @Transactional
    public CheckoutSessionResponseDto createPersonalizedTrackingCheckout(UUID userId, CreateTrackingCheckoutRequest request) {
        if (request.getTripId() == null && request.getFlightId() == null) {
            throw new BadRequestException("Debes proporcionar tripId o flightId para iniciar el pago del seguimiento personalizado.");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con ID: " + userId));

        if (request.getPhone() != null && !request.getPhone().trim().isEmpty()) {
            user.setPhone(request.getPhone().trim());
            user = userRepository.save(user);
        }

        UserTrip trip = resolveOrCreateUserTrip(user, request.getTripId(), request.getFlightId());

        if (Boolean.TRUE.equals(trip.getPersonalizedTracking())) {
            throw new BadRequestException("Este vuelo ya tiene el seguimiento personalizado activo.");
        }

        trip.setTrackingStatus("PENDING_PAYMENT");
        userTripRepository.save(trip);

        Flight flight = trip.getFlight();
        String description = String.format("Seguimiento personalizado en tiempo real - Vuelo %s", flight.getFlightNumber());

        Payment payment = Payment.builder()
                .user(user)
                .trip(trip)
                .provider("STRIPE")
                .mode(stripeClient.isLiveEnabled() ? "LIVE" : "SIMULATED")
                .amount(stripeConfig.getTrackingPriceUsd())
                .currency(stripeConfig.getCurrency())
                .status("PENDING")
                .description(description)
                .build();

        payment = paymentRepository.save(payment);

        String successUrl = hasText(request.getSuccessUrl()) ? request.getSuccessUrl().trim() : stripeConfig.getSuccessUrl();
        String cancelUrl = hasText(request.getCancelUrl()) ? request.getCancelUrl().trim() : stripeConfig.getCancelUrl();

        StripeClient.StripeSessionResult sessionResult = stripeClient.createCheckoutSession(
                StripeClient.CreateStripeSessionCommand.builder()
                        .paymentId(payment.getId())
                        .tripId(trip.getId())
                        .userId(user.getId())
                        .customerEmail(user.getEmail())
                        .productName("Seguimiento Personalizado ChasquiFly - Vuelo " + flight.getFlightNumber())
                        .productDescription("Notificaciones en tiempo real a tu correo y celular registrados sobre estado, puerta, terminal y embarque.")
                        .amount(stripeConfig.getTrackingPriceUsd())
                        .currency(stripeConfig.getCurrency())
                        .successUrl(successUrl)
                        .cancelUrl(cancelUrl)
                        .build()
        );

        payment.setStripeSessionId(sessionResult.getSessionId());
        payment.setStripePaymentIntentId(sessionResult.getPaymentIntentId());
        payment.setCheckoutUrl(sessionResult.getCheckoutUrl());
        payment.setMode(sessionResult.getMode());
        payment = paymentRepository.save(payment);

        String benefitSummary = buildBenefitSummary(user.getEmail(), user.getPhone());

        return CheckoutSessionResponseDto.builder()
                .paymentId(payment.getId())
                .tripId(trip.getId())
                .flightId(flight.getId())
                .flightNumber(flight.getFlightNumber())
                .provider(payment.getProvider())
                .mode(payment.getMode())
                .stripeSessionId(payment.getStripeSessionId())
                .checkoutUrl(payment.getCheckoutUrl())
                .publishableKey(stripeConfig.getPublishableKey())
                .amount(payment.getAmount())
                .currency(payment.getCurrency())
                .status(payment.getStatus())
                .registeredEmail(user.getEmail())
                .registeredPhone(user.getPhone())
                .benefitSummary(benefitSummary)
                .createdAt(payment.getCreatedAt())
                .build();
    }

    @Override
    @Transactional
    public PaymentResponseDto confirmPersonalizedTrackingPayment(UUID userId, ConfirmTrackingPaymentRequest request) {
        Payment payment = resolvePaymentForConfirmation(request);

        if (!payment.getUser().getId().equals(userId)) {
            throw new BadRequestException("No tienes permiso para confirmar este pago.");
        }

        if ("PAID".equalsIgnoreCase(payment.getStatus())) {
            return mapToPaymentResponse(payment, List.of());
        }

        if ("LIVE".equalsIgnoreCase(payment.getMode())) {
            StripeClient.StripeSessionResult session = stripeClient.retrieveCheckoutSession(payment.getStripeSessionId());
            if (!session.isPaid()) {
                throw new BadRequestException("El pago en Stripe aún no figura como completado.");
            }
            return activatePersonalizedTracking(payment, session.getPaymentIntentId());
        }

        if (Boolean.FALSE.equals(request.getSimulateSuccess())) {
            payment.setStatus("FAILED");
            paymentRepository.save(payment);

            UserTrip trip = payment.getTrip();
            if (!Boolean.TRUE.equals(trip.getPersonalizedTracking())) {
                trip.setTrackingStatus("INACTIVE");
                userTripRepository.save(trip);
            }
            throw new BadRequestException("El pago simulado fue rechazado. No se activó el seguimiento personalizado.");
        }

        String paymentIntentId = hasText(payment.getStripePaymentIntentId())
                ? payment.getStripePaymentIntentId()
                : "pi_sim_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);

        return activatePersonalizedTracking(payment, paymentIntentId);
    }

    @Override
    @Transactional
    public void handleStripeWebhook(String payload, String signatureHeader) {
        if (!stripeClient.verifyWebhookSignature(payload, signatureHeader)) {
            throw new BadRequestException("Firma de webhook de Stripe inválida.");
        }

        JsonNode event = stripeClient.parseWebhookEvent(payload);
        if (event == null) {
            throw new BadRequestException("Payload de webhook inválido.");
        }

        String eventType = event.path("type").asText("");
        if ("checkout.session.completed".equals(eventType)) {
            JsonNode sessionNode = event.path("data").path("object");
            String sessionId = sessionNode.path("id").asText("");
            String paymentIntentId = sessionNode.path("payment_intent").asText(null);

            if (hasText(sessionId)) {
                paymentRepository.findByStripeSessionId(sessionId).ifPresent(payment -> {
                    if (!"PAID".equalsIgnoreCase(payment.getStatus())) {
                        activatePersonalizedTracking(payment, paymentIntentId);
                    }
                });
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentResponseDto> getMyPayments(UUID userId) {
        return paymentRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(p -> mapToPaymentResponse(p, List.of()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PaymentResponseDto getPaymentById(UUID userId, UUID paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado con ID: " + paymentId));
        if (!payment.getUser().getId().equals(userId)) {
            throw new BadRequestException("No tienes permiso para consultar este pago.");
        }
        return mapToPaymentResponse(payment, List.of());
    }

    private PaymentResponseDto activatePersonalizedTracking(Payment payment, String paymentIntentId) {
        OffsetDateTime now = OffsetDateTime.now();
        payment.setStatus("PAID");
        payment.setPaidAt(now);
        if (hasText(paymentIntentId)) {
            payment.setStripePaymentIntentId(paymentIntentId);
        }
        payment = paymentRepository.save(payment);

        User user = payment.getUser();
        UserTrip trip = payment.getTrip();
        trip.setPersonalizedTracking(true);
        trip.setTrackingStatus("ACTIVE");
        trip.setTrackingActivatedAt(now);
        trip.setNotifyEmail(user.getEmail());
        trip.setNotifyPhone(user.getPhone());
        trip = userTripRepository.save(trip);

        List<NotificationResponseDto> initialAlerts = notificationService.dispatchTrackingActivatedNotifications(trip);

        log.info("Seguimiento personalizado activado para usuario {} en vuelo {} (modo={})",
                user.getEmail(), trip.getFlight().getFlightNumber(), payment.getMode());

        return mapToPaymentResponse(payment, initialAlerts);
    }

    private UserTrip resolveOrCreateUserTrip(User user, UUID tripId, UUID flightId) {
        if (tripId != null) {
            UserTrip trip = userTripRepository.findById(tripId)
                    .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado con ID: " + tripId));
            if (!trip.getUser().getId().equals(user.getId())) {
                throw new BadRequestException("No tienes permiso para activar seguimiento sobre este viaje.");
            }
            return trip;
        }

        return userTripRepository.findFirstByUserIdAndFlightIdOrderByCreatedAtDesc(user.getId(), flightId)
                .orElseGet(() -> {
                    Flight flight = flightRepository.findById(flightId)
                            .orElseThrow(() -> new ResourceNotFoundException("Vuelo no encontrado con ID: " + flightId));
                    UserTrip newTrip = UserTrip.builder()
                            .user(user)
                            .flight(flight)
                            .notes("Seguimiento personalizado adquirido")
                            .personalizedTracking(false)
                            .trackingStatus("INACTIVE")
                            .build();
                    return userTripRepository.save(newTrip);
                });
    }

    private Payment resolvePaymentForConfirmation(ConfirmTrackingPaymentRequest request) {
        if (request.getPaymentId() != null) {
            return paymentRepository.findById(request.getPaymentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado con ID: " + request.getPaymentId()));
        }
        if (hasText(request.getStripeSessionId())) {
            return paymentRepository.findByStripeSessionId(request.getStripeSessionId().trim())
                    .orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado para la sesión Stripe: " + request.getStripeSessionId()));
        }
        throw new BadRequestException("Debes enviar paymentId o stripeSessionId para confirmar el pago.");
    }

    private PaymentResponseDto mapToPaymentResponse(Payment payment, List<NotificationResponseDto> initialAlerts) {
        UserTrip trip = payment.getTrip();
        User user = payment.getUser();
        boolean active = Boolean.TRUE.equals(trip.getPersonalizedTracking());

        List<String> channels = new ArrayList<>();
        if (hasText(user.getEmail())) {
            channels.add("EMAIL");
        }
        if (hasText(user.getPhone())) {
            channels.add("SMS");
        }

        String notificationMessage = active
                ? buildConfirmedMessage(user.getEmail(), user.getPhone())
                : "Pago registrado con estado: " + payment.getStatus();

        return PaymentResponseDto.builder()
                .paymentId(payment.getId())
                .tripId(trip.getId())
                .flightId(trip.getFlight().getId())
                .flightNumber(trip.getFlight().getFlightNumber())
                .provider(payment.getProvider())
                .mode(payment.getMode())
                .stripeSessionId(payment.getStripeSessionId())
                .stripePaymentIntentId(payment.getStripePaymentIntentId())
                .amount(payment.getAmount())
                .currency(payment.getCurrency())
                .status(payment.getStatus())
                .description(payment.getDescription())
                .paidAt(payment.getPaidAt())
                .createdAt(payment.getCreatedAt())
                .personalizedTrackingActive(active)
                .registeredEmail(user.getEmail())
                .registeredPhone(user.getPhone())
                .notificationChannels(channels)
                .notificationMessage(notificationMessage)
                .initialAlerts(initialAlerts)
                .build();
    }

    private String buildBenefitSummary(String email, String phone) {
        if (hasText(phone)) {
            return String.format(
                    "Al completar el pago de $%s USD, activaremos el seguimiento personalizado y te enviaremos notificaciones en tiempo real a tu correo (%s) y celular (%s) registrados en tu cuenta.",
                    stripeConfig.getTrackingPriceUsd(), email, phone);
        }
        return String.format(
                "Al completar el pago de $%s USD, activaremos el seguimiento personalizado y te enviaremos notificaciones en tiempo real a tu correo (%s) y a tu celular registrado en tu cuenta (puedes agregar tu celular ahora mismo si aún no lo registraste).",
                stripeConfig.getTrackingPriceUsd(), email);
    }

    private String buildConfirmedMessage(String email, String phone) {
        if (hasText(phone)) {
            return String.format(
                    "¡Pago confirmado! Tu seguimiento personalizado está activo. Te enviaremos notificaciones en tiempo real a tu correo (%s) y celular (%s) registrados en tu cuenta.",
                    email, phone);
        }
        return String.format(
                "¡Pago confirmado! Tu seguimiento personalizado está activo. Te enviaremos notificaciones en tiempo real a tu correo (%s). Si deseas alertas por SMS, registra tu celular en tu perfil.",
                email);
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
