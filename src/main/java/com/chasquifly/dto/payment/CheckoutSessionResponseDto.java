package com.chasquifly.dto.payment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Respuesta al iniciar una sesión de pago Stripe para seguimiento personalizado")
public class CheckoutSessionResponseDto {

    private UUID paymentId;
    private UUID tripId;
    private UUID flightId;
    private String flightNumber;
    private String provider;
    private String mode; // SIMULATED or LIVE
    private String stripeSessionId;
    private String checkoutUrl;
    private String publishableKey;
    private BigDecimal amount;
    private String currency;
    private String status;
    private String registeredEmail;
    private String registeredPhone;
    private String benefitSummary;
    private OffsetDateTime createdAt;
}
