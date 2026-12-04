package com.chasquifly.controller;

import com.chasquifly.dto.alert.NotificationResponseDto;
import com.chasquifly.dto.alert.SimulateFlightAlertRequest;
import com.chasquifly.dto.alert.TrackingStatusResponseDto;
import com.chasquifly.dto.alert.UnreadCountResponseDto;
import com.chasquifly.dto.common.ApiResponse;
import com.chasquifly.security.UserPrincipal;
import com.chasquifly.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Controlador REST para gestionar el seguimiento personalizado y la bandeja de notificaciones simuladas
 * (Correo y SMS en tiempo real) del usuario autenticado.
 */
@RestController
@RequestMapping("/api/v1/alerts")
@RequiredArgsConstructor
@SecurityRequirement(name = "BearerAuth")
@Tag(name = "7. Alertas y Notificaciones en Tiempo Real", description = "Bandeja de alertas simuladas (Correo y SMS) y estado del seguimiento personalizado")
public class AlertController {

    private final NotificationService notificationService;

    @GetMapping
    @Operation(summary = "Listar mis notificaciones en tiempo real", description = "Devuelve el historial de notificaciones simuladas (EMAIL y SMS) del usuario.")
    public ResponseEntity<List<NotificationResponseDto>> getMyAlerts(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @RequestParam(required = false) UUID tripId,
            @RequestParam(required = false, defaultValue = "false") boolean unreadOnly) {
        return ResponseEntity.ok(notificationService.getUserNotifications(currentUser.getId(), tripId, unreadOnly));
    }

    @GetMapping("/unread-count")
    @Operation(summary = "Contador de notificaciones no leídas", description = "Retorna el número de alertas pendientes de lectura para mostrar en el navbar.")
    public ResponseEntity<UnreadCountResponseDto> getUnreadCount(@AuthenticationPrincipal UserPrincipal currentUser) {
        return ResponseEntity.ok(notificationService.getUnreadCount(currentUser.getId()));
    }

    @PatchMapping("/{alertId}/read")
    @Operation(summary = "Marcar notificación como leída")
    public ResponseEntity<ApiResponse<NotificationResponseDto>> markAsRead(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID alertId) {
        NotificationResponseDto updated = notificationService.markAsRead(currentUser.getId(), alertId);
        return ResponseEntity.ok(ApiResponse.ok(updated, "Notificación marcada como leída"));
    }

    @PatchMapping("/read-all")
    @Operation(summary = "Marcar todas las notificaciones como leídas")
    public ResponseEntity<ApiResponse<Void>> markAllAsRead(@AuthenticationPrincipal UserPrincipal currentUser) {
        notificationService.markAllAsRead(currentUser.getId());
        return ResponseEntity.ok(ApiResponse.ok(null, "Todas las notificaciones fueron marcadas como leídas"));
    }

    @GetMapping("/trips/{tripId}/tracking-status")
    @Operation(
            summary = "Consultar estado de seguimiento personalizado de un viaje",
            description = "Indica si el viaje tiene seguimiento personalizado activo, los canales registrados (correo y celular) y sus alertas recientes."
    )
    public ResponseEntity<TrackingStatusResponseDto> getTripTrackingStatus(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId) {
        return ResponseEntity.ok(notificationService.getTripTrackingStatus(currentUser.getId(), tripId));
    }

    @PostMapping("/trips/{tripId}/simulate-event")
    @Operation(
            summary = "Simular alerta en tiempo real de vuelo (requiere pago)",
            description = "Dispara una notificación simulada a correo y celular registrados. Retorna HTTP 402 si el vuelo no tiene seguimiento personalizado pagado."
    )
    public ResponseEntity<ApiResponse<List<NotificationResponseDto>>> simulateFlightEvent(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId,
            @Valid @RequestBody SimulateFlightAlertRequest request) {
        List<NotificationResponseDto> dispatched = notificationService.simulateFlightEvent(currentUser.getId(), tripId, request);
        return ResponseEntity.ok(ApiResponse.ok(
                dispatched,
                "Notificación en tiempo real enviada a tu correo y celular registrados."
        ));
    }
}
