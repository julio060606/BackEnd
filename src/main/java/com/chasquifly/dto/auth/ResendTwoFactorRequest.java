package com.chasquifly.dto.auth;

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
@Schema(description = "Solicitud para reenviar un nuevo código OTP de inicio de sesión")
public class ResendTwoFactorRequest {

    @NotBlank(message = "El token de desafío 2FA es obligatorio")
    @Schema(description = "Token temporal devuelto por /auth/login", example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...")
    private String challengeToken;
}
