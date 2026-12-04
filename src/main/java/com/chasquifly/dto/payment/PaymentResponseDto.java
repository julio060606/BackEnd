package com.chasquifly.dto.payment;

import com.chasquifly.dto.alert.NotificationResponseDto;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Detalle de pago y confirmación de activación de seguimiento personalizado")
public class PaymentResponseDto {

    private UUID paymentId;
    private UUID tripId;
    private UUID flightId;
    private String flightNumber;
    private String provider;
    private String mode;
    private String stripeSessionId;
    private String stripePaymentIntentId;
    private BigDecimal amount;
    private String currency;
    private String status;
    private String description;
    private OffsetDateTime paidAt;
    private OffsetDateTime createdAt;
    private boolean personalizedTrackingActive;
    private String registeredEmail;
    private String registeredPhone;
    private List<String> notificationChannels;
    private String notificationMessage;
    private List<NotificationResponseDto> initialAlerts;
}
