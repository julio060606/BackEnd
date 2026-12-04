package com.chasquifly.service;

import com.chasquifly.config.StripeConfig;
import com.chasquifly.dto.alert.NotificationResponseDto;
import com.chasquifly.dto.alert.SimulateFlightAlertRequest;
import com.chasquifly.dto.alert.TrackingStatusResponseDto;
import com.chasquifly.exception.PaymentRequiredException;
import com.chasquifly.model.*;
import com.chasquifly.repository.NotificationQueueRepository;
import com.chasquifly.repository.UserTripRepository;
import com.chasquifly.service.impl.NotificationServiceImpl;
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
class NotificationServiceTest {

    @Mock
    private NotificationQueueRepository notificationQueueRepository;
    @Mock
    private UserTripRepository userTripRepository;

    private StripeConfig stripeConfig;
    private NotificationServiceImpl notificationService;

    private User user;
    private Flight flight;
    private UserTrip unpaidTrip;
    private UserTrip paidTrip;

    @BeforeEach
    void setUp() {
        stripeConfig = new StripeConfig();
        stripeConfig.setTrackingPriceUsd(new BigDecimal("5.00"));
        notificationService = new NotificationServiceImpl(notificationQueueRepository, userTripRepository, stripeConfig);

        user = User.builder()
                .id(UUID.randomUUID())
                .email("carlos@chasquifly.com")
                .firstName("Carlos")
                .lastName("Ramos")
                .phone("+51944555666")
                .build();

        Airport lim = Airport.builder().id(1).iataCode("LIM").city("Lima").build();
        Airport cuz = Airport.builder().id(2).iataCode("CUZ").city("Cusco").build();
        Airline latam = Airline.builder().id(1).iataCode("LA").name("LATAM").build();

        flight = Flight.builder()
                .id(UUID.randomUUID())
                .flightNumber("LA2040")
                .airline(latam)
                .originAirport(lim)
                .destinationAirport(cuz)
                .departureTime(OffsetDateTime.now().plusHours(6))
                .arrivalTime(OffsetDateTime.now().plusHours(7))
                .status("SCHEDULED")
                .gate("A10")
                .terminal("T1")
                .build();

        unpaidTrip = UserTrip.builder()
                .id(UUID.randomUUID())
                .user(user)
                .flight(flight)
                .personalizedTracking(false)
                .trackingStatus("INACTIVE")
                .build();

        paidTrip = UserTrip.builder()
                .id(UUID.randomUUID())
                .user(user)
                .flight(flight)
                .personalizedTracking(true)
                .trackingStatus("ACTIVE")
                .notifyEmail("carlos@chasquifly.com")
                .notifyPhone("+51944555666")
                .build();
    }

    @Test
    @DisplayName("Debe bloquear la simulación de eventos en tiempo real si el usuario no pagó ($5 USD)")
    void simulateFlightEvent_UnpaidThrowsPaymentRequired() {
        when(userTripRepository.findById(unpaidTrip.getId())).thenReturn(Optional.of(unpaidTrip));

        SimulateFlightAlertRequest req = SimulateFlightAlertRequest.builder()
                .eventType("GATE_CHANGE")
                .newGate("B15")
                .build();

        assertThrows(PaymentRequiredException.class,
                () -> notificationService.simulateFlightEvent(user.getId(), unpaidTrip.getId(), req));
        verify(notificationQueueRepository, never()).save(any());
    }

    @Test
    @DisplayName("Debe enviar notificaciones simuladas por correo y SMS cuando el seguimiento está pagado")
    void simulateFlightEvent_PaidDispatchesEmailAndSms() {
        when(userTripRepository.findById(paidTrip.getId())).thenReturn(Optional.of(paidTrip));
        when(notificationQueueRepository.save(any(NotificationQueue.class))).thenAnswer(inv -> {
            NotificationQueue n = inv.getArgument(0);
            if (n.getId() == null) {
                n.setId(UUID.randomUUID());
            }
            return n;
        });

        SimulateFlightAlertRequest req = SimulateFlightAlertRequest.builder()
                .eventType("GATE_CHANGE")
                .newGate("B15")
                .newTerminal("T2")
                .build();

        List<NotificationResponseDto> results = notificationService.simulateFlightEvent(user.getId(), paidTrip.getId(), req);

        assertEquals(2, results.size());
        assertEquals("EMAIL", results.get(0).getChannel());
        assertEquals("carlos@chasquifly.com", results.get(0).getRecipientEmail());
        assertEquals("SMS", results.get(1).getChannel());
        assertEquals("+51944555666", results.get(1).getRecipientPhone());
        assertTrue(results.get(0).getMessagePayload().contains("B15"));
        verify(notificationQueueRepository, times(2)).save(any(NotificationQueue.class));
    }

    @Test
    @DisplayName("Debe retornar el estado de seguimiento personalizado indicando los canales registrados")
    void getTripTrackingStatus_Active() {
        when(userTripRepository.findById(paidTrip.getId())).thenReturn(Optional.of(paidTrip));
        when(notificationQueueRepository.findByUserIdAndTripIdOrderByCreatedAtDesc(user.getId(), paidTrip.getId()))
                .thenReturn(List.of());

        TrackingStatusResponseDto status = notificationService.getTripTrackingStatus(user.getId(), paidTrip.getId());

        assertTrue(status.isPersonalizedTrackingActive());
        assertEquals(new BigDecimal("5.00"), status.getPriceUsd());
        assertEquals(List.of("EMAIL", "SMS"), status.getChannels());
        assertTrue(status.getInfoMessage().contains("carlos@chasquifly.com"));
        assertTrue(status.getInfoMessage().contains("+51944555666"));
    }

    @Test
    @DisplayName("Debe notificar automáticamente a viajes pagos cuando cambia el estado del vuelo")
    void notifyFlightUpdated_NotifiesActiveTrackers() {
        flight.setStatus("BOARDING");
        flight.setGate("G08");
        when(userTripRepository.findByFlightIdAndPersonalizedTrackingTrue(flight.getId()))
                .thenReturn(List.of(paidTrip));
        when(notificationQueueRepository.save(any(NotificationQueue.class))).thenAnswer(inv -> inv.getArgument(0));

        notificationService.notifyFlightUpdated(flight, "SCHEDULED", "A10", "T1");

        verify(notificationQueueRepository, times(2)).save(any(NotificationQueue.class));
    }
}
