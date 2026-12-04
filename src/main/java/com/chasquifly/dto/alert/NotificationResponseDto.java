package com.chasquifly.dto.alert;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Notificación simulada generada por el seguimiento personalizado")
public class NotificationResponseDto {

    private UUID id;
    private UUID tripId;
    private String flightNumber;
    private String type;
    private String channel; // EMAIL, SMS
    private String status;  // PENDING, SENT, FAILED
    private String recipientEmail;
    private String recipientPhone;
    private String subject;
    private String messagePayload;
    private boolean isRead;
    private OffsetDateTime sentAt;
    private OffsetDateTime createdAt;
}
