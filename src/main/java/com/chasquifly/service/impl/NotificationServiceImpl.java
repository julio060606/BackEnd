package com.chasquifly.service.impl;

import com.chasquifly.config.StripeConfig;
import com.chasquifly.dto.alert.NotificationResponseDto;
import com.chasquifly.dto.alert.SimulateFlightAlertRequest;
import com.chasquifly.dto.alert.TrackingStatusResponseDto;
import com.chasquifly.dto.alert.UnreadCountResponseDto;
import com.chasquifly.exception.BadRequestException;
import com.chasquifly.exception.PaymentRequiredException;
import com.chasquifly.exception.ResourceNotFoundException;
import com.chasquifly.model.Flight;
import com.chasquifly.model.NotificationQueue;
import com.chasquifly.model.User;
import com.chasquifly.model.UserTrip;
import com.chasquifly.repository.NotificationQueueRepository;
import com.chasquifly.repository.UserTripRepository;
import com.chasquifly.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Servicio de notificaciones simuladas en tiempo real (Correo y SMS) para viajes con seguimiento personalizado pago.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationServiceImpl implements NotificationService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final NotificationQueueRepository notificationQueueRepository;
    private final UserTripRepository userTripRepository;
    private final StripeConfig stripeConfig;

    @Override
    @Transactional
    public List<NotificationResponseDto> dispatchTrackingActivatedNotifications(UserTrip trip) {
        Flight flight = trip.getFlight();
        User user = trip.getUser();
        String route = formatRoute(flight);
        String departureFormatted = flight.getDepartureTime() != null
                ? flight.getDepartureTime().format(DATE_FORMATTER)
                : "Por confirmar";

        String subject = String.format("[ChasquiFly] Seguimiento personalizado activo para tu vuelo %s", flight.getFlightNumber());
        String body = String.format(
                "Hola %s, tu pago de $%s USD fue confirmado. " +
                "Tu vuelo %s (%s) programado para el %s ahora cuenta con monitoreo en tiempo real. " +
                "Recibirás alertas instantáneas sobre cambios de puerta, terminal, retrasos y abordaje.",
                user.getFirstName(),
                stripeConfig.getTrackingPriceUsd(),
                flight.getFlightNumber(),
                route,
                departureFormatted
        );

        return dispatchMultiChannel(trip, "TRACKING_ACTIVATED", subject, body);
    }

    @Override
    @Transactional
    public List<NotificationResponseDto> dispatchFlightEventNotifications(
            UserTrip trip,
            String eventType,
            String subject,
            String messageBody) {
        return dispatchMultiChannel(trip, eventType, subject, messageBody);
    }

    @Override
    @Transactional
    public void notifyFlightUpdated(Flight updatedFlight, String previousStatus, String previousGate, String previousTerminal) {
        boolean statusChanged = !Objects.equals(previousStatus, updatedFlight.getStatus());
        boolean gateChanged = !Objects.equals(previousGate, updatedFlight.getGate());
        boolean terminalChanged = !Objects.equals(previousTerminal, updatedFlight.getTerminal());

        if (!statusChanged && !gateChanged && !terminalChanged) {
            return;
        }

        List<UserTrip> activeTrips = userTripRepository.findByFlightIdAndPersonalizedTrackingTrue(updatedFlight.getId());
        if (activeTrips.isEmpty()) {
            return;
        }

        String eventType = statusChanged ? "STATUS_CHANGE" : "GATE_CHANGE";
        String subject = String.format("[ChasquiFly LIVE] Actualización en tu vuelo %s (%s)",
                updatedFlight.getFlightNumber(), updatedFlight.getStatus());
        String messageBody = String.format(
                "Actualización en tiempo real para el vuelo %s (%s): Estado actual: %s | Puerta: %s | Terminal: %s.",
                updatedFlight.getFlightNumber(),
                formatRoute(updatedFlight),
                updatedFlight.getStatus(),
                updatedFlight.getGate() != null ? updatedFlight.getGate() : "Por asignar",
                updatedFlight.getTerminal() != null ? updatedFlight.getTerminal() : "Por asignar"
        );

        for (UserTrip trip : activeTrips) {
            dispatchMultiChannel(trip, eventType, subject, messageBody);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationResponseDto> getUserNotifications(UUID userId, UUID tripId, boolean unreadOnly) {
        List<NotificationQueue> records;
        if (tripId != null) {
            UserTrip trip = findOwnedTrip(userId, tripId);
            records = notificationQueueRepository.findByUserIdAndTripIdOrderByCreatedAtDesc(userId, trip.getId());
            if (unreadOnly) {
                records = records.stream().filter(n -> !Boolean.TRUE.equals(n.getIsRead())).toList();
            }
        } else if (unreadOnly) {
            records = notificationQueueRepository.findByUserIdAndIsReadFalseOrderByCreatedAtDesc(userId);
        } else {
            records = notificationQueueRepository.findByUserIdOrderByCreatedAtDesc(userId);
        }

        return records.stream().map(this::mapToDto).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public UnreadCountResponseDto getUnreadCount(UUID userId) {
        return UnreadCountResponseDto.builder()
                .unreadCount(notificationQueueRepository.countByUserIdAndIsReadFalse(userId))
                .build();
    }

    @Override
    @Transactional
    public NotificationResponseDto markAsRead(UUID userId, UUID notificationId) {
        NotificationQueue notification = notificationQueueRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Notificación no encontrada con ID: " + notificationId));

        if (!notification.getUser().getId().equals(userId)) {
            throw new BadRequestException("No tienes permiso para modificar esta notificación");
        }

        notification.setIsRead(true);
        return mapToDto(notificationQueueRepository.save(notification));
    }

    @Override
    @Transactional
    public void markAllAsRead(UUID userId) {
        List<NotificationQueue> unread = notificationQueueRepository.findByUserIdAndIsReadFalseOrderByCreatedAtDesc(userId);
        if (unread.isEmpty()) {
            return;
        }
        unread.forEach(n -> n.setIsRead(true));
        notificationQueueRepository.saveAll(unread);
    }

    @Override
    @Transactional(readOnly = true)
    public TrackingStatusResponseDto getTripTrackingStatus(UUID userId, UUID tripId) {
        UserTrip trip = findOwnedTrip(userId, tripId);
        User user = trip.getUser();
        Flight flight = trip.getFlight();

        boolean active = Boolean.TRUE.equals(trip.getPersonalizedTracking());
        String email = resolveEmail(trip, user);
        String phone = resolvePhone(trip, user);
        List<String> channels = buildChannelsList(email, phone);

        String infoMessage = active
                ? buildActiveInfoMessage(email, phone)
                : String.format(
                    "El seguimiento personalizado aún no está activo para el vuelo %s. Realiza el pago único de $%s USD vía Stripe para recibir notificaciones en tiempo real a tu correo (%s)%s.",
                    flight.getFlightNumber(),
                    stripeConfig.getTrackingPriceUsd(),
                    email,
                    hasText(phone) ? " y celular (" + phone + ")" : ""
                );

        List<NotificationResponseDto> recentAlerts = active
                ? notificationQueueRepository.findByUserIdAndTripIdOrderByCreatedAtDesc(userId, tripId)
                    .stream().map(this::mapToDto).toList()
                : List.of();

        return TrackingStatusResponseDto.builder()
                .tripId(trip.getId())
                .flightId(flight.getId())
                .flightNumber(flight.getFlightNumber())
                .personalizedTrackingActive(active)
                .trackingStatus(trip.getTrackingStatus())
                .trackingActivatedAt(trip.getTrackingActivatedAt())
                .priceUsd(stripeConfig.getTrackingPriceUsd())
                .registeredEmail(email)
                .registeredPhone(phone)
                .channels(channels)
                .infoMessage(infoMessage)
                .recentAlerts(recentAlerts)
                .build();
    }

    @Override
    @Transactional
    public List<NotificationResponseDto> simulateFlightEvent(UUID userId, UUID tripId, SimulateFlightAlertRequest request) {
        UserTrip trip = findOwnedTrip(userId, tripId);

        if (!Boolean.TRUE.equals(trip.getPersonalizedTracking())) {
            throw new PaymentRequiredException(
                    "Acceso bloqueado: debes completar el pago de $" + stripeConfig.getTrackingPriceUsd() +
                    " USD para activar el seguimiento personalizado y recibir notificaciones en tiempo real de este vuelo."
            );
        }

        Flight flight = trip.getFlight();
        String eventType = request.getEventType().trim().toUpperCase();
        String gate = hasText(request.getNewGate()) ? request.getNewGate().trim() : (hasText(flight.getGate()) ? flight.getGate() : "A12");
        String terminal = hasText(request.getNewTerminal()) ? request.getNewTerminal().trim() : (hasText(flight.getTerminal()) ? flight.getTerminal() : "T1");

        String subject = buildSimulatedSubject(flight, eventType);
        String body = hasText(request.getCustomMessage())
                ? request.getCustomMessage().trim()
                : buildSimulatedBody(flight, eventType, gate, terminal);

        return dispatchMultiChannel(trip, eventType, subject, body);
    }

    private List<NotificationResponseDto> dispatchMultiChannel(UserTrip trip, String type, String subject, String body) {
        User user = trip.getUser();
        String email = resolveEmail(trip, user);
        String phone = resolvePhone(trip, user);
        OffsetDateTime now = OffsetDateTime.now();

        List<NotificationQueue> created = new ArrayList<>();

        // 1. Notificación simulada por Correo Electrónico
        if (hasText(email)) {
            NotificationQueue emailNotification = NotificationQueue.builder()
                    .user(user)
                    .trip(trip)
                    .notifyTime(now)
                    .type(type)
                    .status("SENT")
                    .sentAt(now)
                    .channel("EMAIL")
                    .recipientEmail(email)
                    .subject(subject)
                    .messagePayload(body)
                    .isRead(false)
                    .build();
            created.add(notificationQueueRepository.save(emailNotification));
            logSimulatedEmail(email, subject, body);
        }

        // 2. Notificación simulada por SMS al celular registrado
        if (hasText(phone)) {
            String smsSubject = "[SMS] " + trip.getFlight().getFlightNumber() + " - " + type;
            String smsBody = String.format("ChasquiFly Alerta (%s): %s", trip.getFlight().getFlightNumber(), body);
            NotificationQueue smsNotification = NotificationQueue.builder()
                    .user(user)
                    .trip(trip)
                    .notifyTime(now)
                    .type(type)
                    .status("SENT")
                    .sentAt(now)
                    .channel("SMS")
                    .recipientPhone(phone)
                    .subject(smsSubject)
                    .messagePayload(smsBody)
                    .isRead(false)
                    .build();
            created.add(notificationQueueRepository.save(smsNotification));
            logSimulatedSms(phone, smsBody);
        }

        return created.stream().map(this::mapToDto).toList();
    }

    private UserTrip findOwnedTrip(UUID userId, UUID tripId) {
        UserTrip trip = userTripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado con ID: " + tripId));
        if (!trip.getUser().getId().equals(userId)) {
            throw new BadRequestException("No tienes permiso para acceder a este viaje");
        }
        return trip;
    }

    private String buildSimulatedSubject(Flight flight, String eventType) {
        return switch (eventType) {
            case "GATE_CHANGE" -> String.format("[ChasquiFly] Cambio de puerta para tu vuelo %s", flight.getFlightNumber());
            case "BOARDING" -> String.format("[ChasquiFly] ¡Embarque iniciado! Vuelo %s", flight.getFlightNumber());
            case "DELAYED" -> String.format("[ChasquiFly] Alerta de retraso en tu vuelo %s", flight.getFlightNumber());
            case "CANCELLED" -> String.format("[ChasquiFly] Alerta crítica: vuelo %s cancelado", flight.getFlightNumber());
            case "REMINDER_3H" -> String.format("[ChasquiFly] Tu vuelo %s despega en 3 horas", flight.getFlightNumber());
            default -> String.format("[ChasquiFly] Actualización en tiempo real - Vuelo %s", flight.getFlightNumber());
        };
    }

    private String buildSimulatedBody(Flight flight, String eventType, String gate, String terminal) {
        String route = formatRoute(flight);
        return switch (eventType) {
            case "GATE_CHANGE" -> String.format(
                    "Tu vuelo %s (%s) cambió a la Puerta %s en Terminal %s. Acércate con anticipación.",
                    flight.getFlightNumber(), route, gate, terminal);
            case "BOARDING" -> String.format(
                    "El embarque de tu vuelo %s (%s) ha comenzado en la Puerta %s, Terminal %s.",
                    flight.getFlightNumber(), route, gate, terminal);
            case "DELAYED" -> String.format(
                    "Tu vuelo %s (%s) presenta un retraso operativo estimado de 40 minutos. Puerta asignada: %s (%s).",
                    flight.getFlightNumber(), route, gate, terminal);
            case "CANCELLED" -> String.format(
                    "El vuelo %s (%s) ha sido marcado como CANCELADO por la aerolínea. Revisa opciones de reprogramación.",
                    flight.getFlightNumber(), route);
            case "REMINDER_3H" -> String.format(
                    "Faltan 3 horas para el despegue de tu vuelo %s (%s). Dirígete al Terminal %s, Puerta %s.",
                    flight.getFlightNumber(), route, terminal, gate);
            default -> String.format(
                    "Actualización en tiempo real del vuelo %s (%s): Estado %s, Puerta %s, Terminal %s.",
                    flight.getFlightNumber(), route, flight.getStatus(), gate, terminal);
        };
    }

    private void logSimulatedEmail(String email, String subject, String body) {
        log.info("\n==================== CORREO EN TIEMPO REAL (SIMULACIÓN) ====================\n" +
                        "Para: {}\nAsunto: {}\nMensaje: {}\n" +
                        "============================================================================",
                email, subject, body);
    }

    private void logSimulatedSms(String phone, String smsBody) {
        log.info("\n===================== SMS EN TIEMPO REAL (SIMULACIÓN) ======================\n" +
                        "Celular: {}\nMensaje: {}\n" +
                        "============================================================================",
                phone, smsBody);
    }

    private String formatRoute(Flight flight) {
        String origin = flight.getOriginAirport() != null ? flight.getOriginAirport().getIataCode() : "---";
        String dest = flight.getDestinationAirport() != null ? flight.getDestinationAirport().getIataCode() : "---";
        return origin + " -> " + dest;
    }

    private String resolveEmail(UserTrip trip, User user) {
        return hasText(trip.getNotifyEmail()) ? trip.getNotifyEmail() : user.getEmail();
    }

    private String resolvePhone(UserTrip trip, User user) {
        return hasText(trip.getNotifyPhone()) ? trip.getNotifyPhone() : user.getPhone();
    }

    private List<String> buildChannelsList(String email, String phone) {
        List<String> channels = new ArrayList<>();
        if (hasText(email)) {
            channels.add("EMAIL");
        }
        if (hasText(phone)) {
            channels.add("SMS");
        }
        return channels;
    }

    private String buildActiveInfoMessage(String email, String phone) {
        if (hasText(phone)) {
            return String.format(
                    "Seguimiento personalizado activo. Se enviarán notificaciones en tiempo real a tu correo (%s) y celular (%s) registrados en tu cuenta.",
                    email, phone);
        }
        return String.format(
                "Seguimiento personalizado activo. Se enviarán notificaciones en tiempo real a tu correo (%s). Registra tu celular en tu perfil para activar también alertas por SMS.",
                email);
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private NotificationResponseDto mapToDto(NotificationQueue n) {
        return NotificationResponseDto.builder()
                .id(n.getId())
                .tripId(n.getTrip().getId())
                .flightNumber(n.getTrip().getFlight().getFlightNumber())
                .type(n.getType())
                .channel(n.getChannel())
                .status(n.getStatus())
                .recipientEmail(n.getRecipientEmail())
                .recipientPhone(n.getRecipientPhone())
                .subject(n.getSubject())
                .messagePayload(n.getMessagePayload())
                .isRead(Boolean.TRUE.equals(n.getIsRead()))
                .sentAt(n.getSentAt())
                .createdAt(n.getCreatedAt())
                .build();
    }
}
