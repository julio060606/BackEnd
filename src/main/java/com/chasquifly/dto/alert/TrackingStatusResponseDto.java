package com.chasquifly.dto.alert;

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
@Schema(description = "Estado del seguimiento personalizado de un vuelo guardado y sus alertas recientes")
public class TrackingStatusResponseDto {

    private UUID tripId;
    private UUID flightId;
    private String flightNumber;
    private boolean personalizedTrackingActive;
    private String trackingStatus;
    private OffsetDateTime trackingActivatedAt;
    private BigDecimal priceUsd;
    private String registeredEmail;
    private String registeredPhone;
    private List<String> channels;
    private String infoMessage;
    private List<NotificationResponseDto> recentAlerts;
}
