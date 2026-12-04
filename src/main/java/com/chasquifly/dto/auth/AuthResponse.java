package com.chasquifly.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Respuesta de autenticación con tokens JWT")
public class AuthResponse {

    @Schema(description = "Token de acceso JWT válido por 15 minutos", example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...")
    /** Token de autorizacion Bearer con claims de usuario y expiracion corta (15 min). */
    private String accessToken;

    @Schema(description = "Token de refresco válido por 7 días", example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...")
    /** Token de larga duracion (7 dias) utilizado para regenerar el access token sin reingresar credenciales. */
    private String refreshToken;

    @Schema(description = "Tipo de token", example = "Bearer")
    @Builder.Default
    /** Esquema de autorizacion HTTP standard, por defecto Bearer. */
    private String tokenType = "Bearer";

    @Schema(description = "Tiempo de expiración del access token en segundos", example = "900")
    /** Tiempo de vigencia del access token en segundos (por defecto 900 s = 15 minutos). */
    private long expiresIn;

    @Schema(description = "Datos básicos del usuario autenticado")
    /** Informacion de perfil resumida del usuario que inicio sesion. */
    private UserSummaryDto user;

    @Schema(description = "Indica si se requiere verificación en dos pasos (2FA) por correo electrónico", example = "false")
    @Builder.Default
    private boolean requiresTwoFactor = false;

    @Schema(description = "Token temporal de desafío 2FA (válido 5 min) cuando requiresTwoFactor es true")
    private String challengeToken;

    @Schema(description = "Correo electrónico enmascarado al que se envió el código OTP", example = "ju***@gmail.com")
    private String maskedEmail;

    @Schema(description = "Mensaje informativo del proceso de autenticación")
    private String message;
}
