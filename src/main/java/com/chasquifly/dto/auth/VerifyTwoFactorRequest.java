package com.chasquifly.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Solicitud de verificación de código OTP para autenticación de dos factores (2FA)")
public class VerifyTwoFactorRequest {

    @NotBlank(message = "El token de desafío 2FA es obligatorio")
    @Schema(description = "Token temporal devuelto por /auth/login", example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...")
    private String challengeToken;

    @NotBlank(message = "El código de verificación es obligatorio")
    @Pattern(regexp = "^\\d{6}$", message = "El código debe tener exactamente 6 dígitos numéricos")
    @Schema(description = "Código OTP de 6 dígitos enviado al correo", example = "482915")
    private String code;
}
