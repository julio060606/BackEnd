package com.chasquifly.service;

import com.chasquifly.dto.alert.NotificationResponseDto;
import com.chasquifly.dto.alert.SimulateFlightAlertRequest;
import com.chasquifly.dto.alert.TrackingStatusResponseDto;
import com.chasquifly.dto.alert.UnreadCountResponseDto;
import com.chasquifly.model.Flight;
import com.chasquifly.model.UserTrip;

import java.util.List;
import java.util.UUID;

public interface NotificationService {

    List<NotificationResponseDto> dispatchTrackingActivatedNotifications(UserTrip trip);

    List<NotificationResponseDto> dispatchFlightEventNotifications(UserTrip trip, String eventType, String subject, String messageBody);

    void notifyFlightUpdated(Flight updatedFlight, String previousStatus, String previousGate, String previousTerminal);

    List<NotificationResponseDto> getUserNotifications(UUID userId, UUID tripId, boolean unreadOnly);

    UnreadCountResponseDto getUnreadCount(UUID userId);

    NotificationResponseDto markAsRead(UUID userId, UUID notificationId);

    void markAllAsRead(UUID userId);

    TrackingStatusResponseDto getTripTrackingStatus(UUID userId, UUID tripId);

    List<NotificationResponseDto> simulateFlightEvent(UUID userId, UUID tripId, SimulateFlightAlertRequest request);
}
