package com.chasquifly.dto.payment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Solicitud para iniciar el checkout de Stripe ($5.00 USD) y activar seguimiento personalizado")
public class CreateTrackingCheckoutRequest {

    @Schema(description = "UUID del viaje guardado en Mis Vuelos (opcional si se envía flightId)")
    private UUID tripId;

    @Schema(description = "UUID del vuelo si aún no fue guardado en Mis Vuelos (se guardará automáticamente)")
    private UUID flightId;

    @Schema(description = "Celular opcional para registrar o actualizar en la cuenta antes de activar alertas SMS", example = "+51987654321")
    private String phone;

    @Schema(description = "URL de retorno tras pago exitoso (opcional; por defecto usa app.stripe.success-url)")
    private String successUrl;

    @Schema(description = "URL de retorno si el usuario cancela el pago (opcional; por defecto usa app.stripe.cancel-url)")
    private String cancelUrl;
}
