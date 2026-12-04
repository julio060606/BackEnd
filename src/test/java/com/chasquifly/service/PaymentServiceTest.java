package com.chasquifly.service;

import com.chasquifly.client.stripe.StripeClient;
import com.chasquifly.config.StripeConfig;
import com.chasquifly.dto.alert.NotificationResponseDto;
import com.chasquifly.dto.payment.CheckoutSessionResponseDto;
import com.chasquifly.dto.payment.ConfirmTrackingPaymentRequest;
import com.chasquifly.dto.payment.CreateTrackingCheckoutRequest;
import com.chasquifly.dto.payment.PaymentResponseDto;
import com.chasquifly.exception.BadRequestException;
import com.chasquifly.model.*;
import com.chasquifly.repository.PaymentRepository;
import com.chasquifly.repository.UserRepository;
import com.chasquifly.repository.UserTripRepository;
import com.chasquifly.service.impl.PaymentServiceImpl;
import com.chasquifly.service.impl.TripFlightResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private UserTripRepository userTripRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private TripFlightResolver tripFlightResolver;
    @Mock
    private NotificationService notificationService;

    private StripeConfig stripeConfig;
    private StripeClient stripeClient;
    private PaymentServiceImpl paymentService;

    private User user;
    private Flight flight;
    private UserTrip trip;

    @BeforeEach
    void setUp() {
        stripeConfig = new StripeConfig();
        stripeConfig.setEnabled(false);
        stripeConfig.setMockEnabled(true);
        stripeConfig.setTrackingPriceUsd(new BigDecimal("5.00"));
        stripeConfig.setCurrency("USD");
        stripeConfig.setPublishableKey("pk_test_sim");

        stripeClient = new StripeClient(stripeConfig);
        paymentService = new PaymentServiceImpl(
                paymentRepository, userTripRepository, userRepository, tripFlightResolver,
                stripeClient, stripeConfig, notificationService
        );

        user = User.builder()
                .id(UUID.randomUUID())
                .email("viajero@chasquifly.com")
                .firstName("Ana")
                .lastName("Torres")
                .phone("+51999111222")
                .build();

        Airline airline = Airline.builder().id(1).iataCode("LA").name("LATAM").build();
        Airport lim = Airport.builder().id(1).iataCode("LIM").city("Lima").build();
        Airport cuz = Airport.builder().id(2).iataCode("CUZ").city("Cusco").build();

        flight = Flight.builder()
                .id(UUID.randomUUID())
                .flightNumber("LA2040")
                .airline(airline)
                .originAirport(lim)
                .destinationAirport(cuz)
                .departureTime(OffsetDateTime.now().plusDays(1))
                .arrivalTime(OffsetDateTime.now().plusDays(1).plusHours(1))
                .basePrice(new BigDecimal("75.00"))
                .durationMinutes(80)
                .status("SCHEDULED")
                .build();

        trip = UserTrip.builder()
                .id(UUID.randomUUID())
                .user(user)
                .flight(flight)
                .personalizedTracking(false)
                .trackingStatus("INACTIVE")
                .build();
    }

    @Test
    @DisplayName("Debe crear sesión de checkout Stripe simulada por $5.00 USD para un viaje guardado")
    void createCheckout_SimulatedSuccess() {
        when(userRepository.findForTripUpdate(user.getId())).thenReturn(Optional.of(user));
        when(userTripRepository.findById(trip.getId())).thenReturn(Optional.of(trip));
        when(userTripRepository.save(any(UserTrip.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(UUID.randomUUID());
            }
            return p;
        });

        CreateTrackingCheckoutRequest req = CreateTrackingCheckoutRequest.builder()
                .tripId(trip.getId())
                .build();

        CheckoutSessionResponseDto session = paymentService.createPersonalizedTrackingCheckout(user.getId(), req);

        assertNotNull(session);
        assertEquals("STRIPE", session.getProvider());
        assertEquals("SIMULATED", session.getMode());
        assertEquals(new BigDecimal("5.00"), session.getAmount());
        assertEquals("USD", session.getCurrency());
        assertTrue(session.getStripeSessionId().startsWith("cs_sim_"));
        assertEquals("PENDING", session.getStatus());
        assertEquals("viajero@chasquifly.com", session.getRegisteredEmail());
        assertEquals("+51999111222", session.getRegisteredPhone());
        assertTrue(session.getBenefitSummary().contains("viajero@chasquifly.com"));
        assertTrue(session.getBenefitSummary().contains("+51999111222"));
    }

    @Test
    @DisplayName("Debe permitir iniciar checkout pasando solo flightId y registrar teléfono si se incluye")
    void createCheckout_ByFlightIdCreatesTripAndUpdatesPhone() {
        user.setPhone(null);
        when(userRepository.findForTripUpdate(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userTripRepository.findFirstByUserIdAndFlightIdOrderByCreatedAtDesc(user.getId(), flight.getId()))
                .thenReturn(Optional.empty());
        when(tripFlightResolver.resolve(flight.getId())).thenReturn(flight);
        when(userTripRepository.save(any(UserTrip.class))).thenAnswer(inv -> {
            UserTrip t = inv.getArgument(0);
            if (t.getId() == null) {
                t.setId(UUID.randomUUID());
            }
            return t;
        });
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(UUID.randomUUID());
            }
            return p;
        });

        CreateTrackingCheckoutRequest req = CreateTrackingCheckoutRequest.builder()
                .flightId(flight.getId())
                .phone("+51988777666")
                .build();

        CheckoutSessionResponseDto session = paymentService.createPersonalizedTrackingCheckout(user.getId(), req);

        assertNotNull(session.getTripId());
        assertEquals("+51988777666", session.getRegisteredPhone());
        verify(userRepository).save(user);
    }

    @Test
    @DisplayName("Debe rechazar checkout si el viaje ya tiene seguimiento personalizado activo")
    void createCheckout_AlreadyActiveThrowsBadRequest() {
        trip.setPersonalizedTracking(true);
        when(userRepository.findForTripUpdate(user.getId())).thenReturn(Optional.of(user));
        when(userTripRepository.findById(trip.getId())).thenReturn(Optional.of(trip));

        CreateTrackingCheckoutRequest req = CreateTrackingCheckoutRequest.builder()
                .tripId(trip.getId())
                .build();

        assertThrows(BadRequestException.class,
                () -> paymentService.createPersonalizedTrackingCheckout(user.getId(), req));
    }

    @Test
    @DisplayName("Debe confirmar pago simulado, activar seguimiento personalizado y disparar alertas iniciales")
    void confirmPayment_SimulatedSuccess() {
        UUID paymentId = UUID.randomUUID();
        Payment pending = Payment.builder()
                .id(paymentId)
                .user(user)
                .trip(trip)
                .provider("STRIPE")
                .mode("SIMULATED")
                .stripeSessionId("cs_sim_123")
                .amount(new BigDecimal("5.00"))
                .currency("USD")
                .status("PENDING")
                .build();

        NotificationResponseDto emailAlert = NotificationResponseDto.builder()
                .id(UUID.randomUUID())
                .channel("EMAIL")
                .status("SENT")
                .recipientEmail("viajero@chasquifly.com")
                .build();
        NotificationResponseDto smsAlert = NotificationResponseDto.builder()
                .id(UUID.randomUUID())
                .channel("SMS")
                .status("SENT")
                .recipientPhone("+51999111222")
                .build();

        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(pending));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userTripRepository.save(any(UserTrip.class))).thenAnswer(inv -> inv.getArgument(0));
        when(notificationService.dispatchTrackingActivatedNotifications(any(UserTrip.class)))
                .thenReturn(List.of(emailAlert, smsAlert));

        ConfirmTrackingPaymentRequest req = ConfirmTrackingPaymentRequest.builder()
                .paymentId(paymentId)
                .simulateSuccess(true)
                .build();

        PaymentResponseDto response = paymentService.confirmPersonalizedTrackingPayment(user.getId(), req);

        assertEquals("PAID", response.getStatus());
        assertTrue(response.isPersonalizedTrackingActive());
        assertEquals(List.of("EMAIL", "SMS"), response.getNotificationChannels());
        assertEquals(2, response.getInitialAlerts().size());
        assertTrue(response.getNotificationMessage().contains("viajero@chasquifly.com"));
        assertTrue(response.getNotificationMessage().contains("+51999111222"));
        assertTrue(trip.getPersonalizedTracking());
        assertEquals("ACTIVE", trip.getTrackingStatus());
    }

    @Test
    @DisplayName("Debe marcar el pago como FAILED y mantener el seguimiento inactivo cuando la simulación falla")
    void confirmPayment_SimulatedFailure() {
        UUID paymentId = UUID.randomUUID();
        Payment pending = Payment.builder()
                .id(paymentId)
                .user(user)
                .trip(trip)
                .mode("SIMULATED")
                .status("PENDING")
                .build();

        when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(pending));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userTripRepository.save(any(UserTrip.class))).thenAnswer(inv -> inv.getArgument(0));

        ConfirmTrackingPaymentRequest req = ConfirmTrackingPaymentRequest.builder()
                .paymentId(paymentId)
                .simulateSuccess(false)
                .build();

        assertThrows(BadRequestException.class,
                () -> paymentService.confirmPersonalizedTrackingPayment(user.getId(), req));
        assertEquals("FAILED", pending.getStatus());
        assertFalse(trip.getPersonalizedTracking());
        assertEquals("INACTIVE", trip.getTrackingStatus());
        verify(notificationService, never()).dispatchTrackingActivatedNotifications(any());
    }
}
