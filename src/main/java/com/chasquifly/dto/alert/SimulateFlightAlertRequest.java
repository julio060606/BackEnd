package com.chasquifly.dto.alert;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Solicitud para simular un evento de vuelo en tiempo real y disparar notificaciones a correo y celular")
public class SimulateFlightAlertRequest {

    @NotBlank(message = "El tipo de evento es obligatorio (BOARDING, GATE_CHANGE, DELAYED, CANCELLED, REMINDER_3H)")
    @Schema(description = "Tipo de evento operativo a simular", example = "GATE_CHANGE")
    private String eventType;

    @Schema(description = "Nueva puerta de embarque simulada (opcional)", example = "B14")
    private String newGate;

    @Schema(description = "Nueva terminal simulada (opcional)", example = "T2")
    private String newTerminal;

    @Schema(description = "Mensaje personalizado adicional (opcional)", example = "Tu vuelo ha cambiado a la puerta B14. Embarque inicia en 25 minutos.")
    private String customMessage;
}
