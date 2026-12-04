package com.chasquifly.dto.trip;

import com.chasquifly.dto.flight.FlightResponseDto;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO de respuesta que expone el detalle de un viaje guardado en el itinerario del usuario (RF-09).
 * Integra el modelo de vuelo completo junto con los metadatos personales de reserva bajo OpenAPI 3 (RNF-05).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Detalle de un viaje guardado en el itinerario del usuario")
public class TripResponseDto {

    /** Identificador único del registro en el itinerario personal. */
    @Schema(description = "Identificador único del viaje guardado", example = "6fa459ea-ee8a-3ca4-894e-db77e160355e")
    private UUID tripId;

    /** Representación completa del vuelo comercial asociado (aerolínea, aeropuertos, horarios y tarifa). */
    @Schema(description = "Datos completos del vuelo asociado")
    private FlightResponseDto flight;

    /** Código de reserva PNR o referencia alfanumérica ingresada por el usuario (máximo 50 caracteres). */
    @Schema(description = "Código de reserva o referencia interna", example = "CHASQ-84920")
    private String bookingReference;

    /** Anotaciones o recordatorios personales vinculados al itinerario de viaje. */
    @Schema(description = "Notas personalizadas del usuario", example = "Viaje familiar de vacaciones")
    private String notes;

    /** Marca temporal UTC de auditoría generada automáticamente al registrar el viaje. */
    @Schema(description = "Fecha de registro del viaje")
    private OffsetDateTime createdAt;

    /** Indica si el viaje cuenta con el servicio pago de seguimiento personalizado en tiempo real. */
    @Schema(description = "Indica si el seguimiento personalizado ($5 USD) está activo", example = "true")
    private boolean personalizedTracking;

    /** Estado del seguimiento personalizado: INACTIVE, PENDING_PAYMENT o ACTIVE. */
    @Schema(description = "Estado del seguimiento personalizado", example = "ACTIVE")
    private String trackingStatus;

    /** Fecha y hora en la que se activó el seguimiento personalizado. */
    @Schema(description = "Fecha de activación del seguimiento personalizado")
    private OffsetDateTime trackingActivatedAt;

    /** Correo registrado al cual se envían las notificaciones en tiempo real. */
    @Schema(description = "Correo registrado para notificaciones en tiempo real")
    private String notifyEmail;

    /** Celular registrado al cual se envían las notificaciones SMS en tiempo real. */
    @Schema(description = "Celular registrado para notificaciones SMS en tiempo real")
    private String notifyPhone;

    /** Mensaje informativo sobre el estado del seguimiento y canales de notificación. */
    @Schema(description = "Mensaje informativo de los canales de notificación o requisito de pago")
    private String trackingInfoMessage;
}
