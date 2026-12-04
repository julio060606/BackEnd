package com.chasquifly.service;

import com.chasquifly.model.Flight;
import com.chasquifly.model.UserTrip;
import com.chasquifly.repository.NotificationQueueRepository;
import com.chasquifly.repository.UserTripRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Evaluador periódico para viajes con seguimiento personalizado activo ($5 USD).
 * Genera notificaciones simuladas de proximidad (24h y 3h antes del vuelo) por correo y celular.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TrackingNotificationScheduler {

    private final UserTripRepository userTripRepository;
    private final NotificationQueueRepository notificationQueueRepository;
    private final NotificationService notificationService;

    @Scheduled(fixedDelayString = "${app.notifications.scheduler-interval-ms:300000}")
    @Transactional
    public void evaluateTrackedFlights() {
        List<UserTrip> activeTrips = userTripRepository.findByPersonalizedTrackingTrue();
        if (activeTrips.isEmpty()) {
            return;
        }

        OffsetDateTime now = OffsetDateTime.now();
        for (UserTrip trip : activeTrips) {
            Flight flight = trip.getFlight();
            if (flight == null || flight.getDepartureTime() == null) {
                continue;
            }

            long minutesUntilDeparture = Duration.between(now, flight.getDepartureTime()).toMinutes();
            if (minutesUntilDeparture <= 0) {
                continue;
            }

            if (minutesUntilDeparture <= 180) {
                dispatchOnce(trip, "PROXIMITY_3H",
                        String.format("[ChasquiFly] ¡Tu vuelo %s despega en menos de 3 horas!", flight.getFlightNumber()),
                        String.format("Recordatorio en tiempo real: tu vuelo %s despega pronto. Puerta: %s | Terminal: %s.",
                                flight.getFlightNumber(),
                                flight.getGate() != null ? flight.getGate() : "Por confirmar",
                                flight.getTerminal() != null ? flight.getTerminal() : "Por confirmar"));
            } else if (minutesUntilDeparture <= 1440) {
                dispatchOnce(trip, "PROXIMITY_24H",
                        String.format("[ChasquiFly] Tu vuelo %s despega en menos de 24 horas", flight.getFlightNumber()),
                        String.format("Recordatorio en tiempo real: ya puedes realizar el check-in para tu vuelo %s.",
                                flight.getFlightNumber()));
            }
        }
    }

    private void dispatchOnce(UserTrip trip, String type, String subject, String body) {
        boolean alreadySent = notificationQueueRepository.existsByTripIdAndTypeAndChannel(trip.getId(), type, "EMAIL");
        if (!alreadySent) {
            log.debug("Disparando alerta programada {} para viaje {}", type, trip.getId());
            notificationService.dispatchFlightEventNotifications(trip, type, subject, body);
        }
    }
}
