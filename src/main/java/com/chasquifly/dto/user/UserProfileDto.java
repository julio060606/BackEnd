package com.chasquifly.dto.user;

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
@Schema(description = "Perfil del usuario autenticado con estadísticas de vuelos y alertas")
public class UserProfileDto {

    private UUID id;
    private String email;
    private String firstName;
    private String lastName;
    private String phone;
    private String role;
    private OffsetDateTime createdAt;
    private long savedTripsCount;
    private long activeTrackedTripsCount;
    private long unreadAlertsCount;
}
