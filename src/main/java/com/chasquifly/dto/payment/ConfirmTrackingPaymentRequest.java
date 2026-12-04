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
@Schema(description = "Solicitud para confirmar un pago de seguimiento personalizado (Stripe o simulado)")
public class ConfirmTrackingPaymentRequest {

    @Schema(description = "UUID del pago generado en el checkout")
    private UUID paymentId;

    @Schema(description = "ID de sesión de Stripe (ej. cs_sim_... o cs_test_...)")
    private String stripeSessionId;

    @Schema(description = "En modo simulado, indica si la simulación debe aprobar (true) o rechazar (false) el pago", example = "true")
    @Builder.Default
    private Boolean simulateSuccess = true;
}
