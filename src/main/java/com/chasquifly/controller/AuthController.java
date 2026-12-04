package com.chasquifly.controller;

import com.chasquifly.dto.auth.*;
import com.chasquifly.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Controlador de Autenticacion ChasquiFly.
 * Expone endpoints OpenAPI para registro (201), inicio de sesion con 2FA (200, 401),
 * recuperacion de contrasena por OTP (200, 400) y refresco JWT (200, 401).
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "1. Autenticación", description = "Endpoints de registro, inicio de sesión con 2FA, recuperación de contraseña y refresco de tokens JWT")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    @Operation(summary = "Registrar nuevo usuario", description = "Crea una nueva cuenta de usuario y retorna el token JWT")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Usuario creado exitosamente",
            content = @Content(schema = @Schema(implementation = AuthResponse.class))),
        @ApiResponse(responseCode = "400", description = "Datos de registro inválidos o email ya registrado",
            content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Error interno del servidor",
            content = @Content(schema = @Schema()))
    })
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    @PostMapping("/login")
    @Operation(summary = "Iniciar sesión (Paso 1 - Credenciales)", description = "Valida email y contraseña y envía un código OTP 2FA por correo vía Brevo")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Credenciales válidas — retorna challengeToken para verificación 2FA (o tokens si 2FA está desactivado)",
            content = @Content(schema = @Schema(implementation = AuthResponse.class))),
        @ApiResponse(responseCode = "401", description = "Credenciales incorrectas (email o contraseña inválida)",
            content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "400", description = "Cuerpo de la petición inválido",
            content = @Content(schema = @Schema()))
    })
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/verify-2fa")
    @Operation(summary = "Verificar código 2FA (Paso 2 - OTP)", description = "Valida el código de 6 dígitos enviado al correo y emite los tokens JWT de sesión")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Código válido — retorna accessToken y refreshToken",
            content = @Content(schema = @Schema(implementation = AuthResponse.class))),
        @ApiResponse(responseCode = "400", description = "Código incorrecto, expirado o token de desafío inválido",
            content = @Content(schema = @Schema()))
    })
    public ResponseEntity<AuthResponse> verifyTwoFactor(@Valid @RequestBody VerifyTwoFactorRequest request) {
        AuthResponse response = authService.verifyTwoFactor(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/resend-2fa")
    @Operation(summary = "Reenviar código 2FA", description = "Invalida códigos previos y envía un nuevo código OTP de 6 dígitos al correo")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Nuevo código enviado exitosamente",
            content = @Content(schema = @Schema(implementation = com.chasquifly.dto.common.ApiResponse.class))),
        @ApiResponse(responseCode = "400", description = "Token de desafío expirado o inválido",
            content = @Content(schema = @Schema()))
    })
    public ResponseEntity<com.chasquifly.dto.common.ApiResponse<Void>> resendTwoFactor(
            @Valid @RequestBody ResendTwoFactorRequest request) {
        authService.resendTwoFactorCode(request);
        return ResponseEntity.ok(com.chasquifly.dto.common.ApiResponse.ok(null,
                "Se ha enviado un nuevo código de verificación a tu correo electrónico."));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Solicitar recuperación de contraseña", description = "Envía un código OTP de 6 dígitos por correo vía Brevo si la cuenta existe")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Solicitud procesada",
            content = @Content(schema = @Schema(implementation = com.chasquifly.dto.common.ApiResponse.class))),
        @ApiResponse(responseCode = "400", description = "Formato de correo inválido",
            content = @Content(schema = @Schema()))
    })
    public ResponseEntity<com.chasquifly.dto.common.ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request) {
        authService.forgotPassword(request);
        return ResponseEntity.ok(com.chasquifly.dto.common.ApiResponse.ok(null,
                "Si el correo electrónico está registrado, recibirás un código de verificación de 6 dígitos."));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Restablecer contraseña con código OTP", description = "Verifica el código OTP recibido por correo y actualiza la contraseña del usuario")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Contraseña actualizada exitosamente",
            content = @Content(schema = @Schema(implementation = com.chasquifly.dto.common.ApiResponse.class))),
        @ApiResponse(responseCode = "400", description = "Código OTP inválido, expirado o datos incorrectos",
            content = @Content(schema = @Schema()))
    })
    public ResponseEntity<com.chasquifly.dto.common.ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request) {
        authService.resetPassword(request);
        return ResponseEntity.ok(com.chasquifly.dto.common.ApiResponse.ok(null,
                "Tu contraseña ha sido restablecida exitosamente. Ya puedes iniciar sesión."));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refrescar token JWT", description = "Genera un nuevo access token utilizando un refresh token válido")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Token renovado exitosamente",
            content = @Content(schema = @Schema(implementation = AuthResponse.class))),
        @ApiResponse(responseCode = "401", description = "Refresh token expirado o inválido",
            content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "400", description = "Cuerpo de la petición inválido",
            content = @Content(schema = @Schema()))
    })
    public ResponseEntity<AuthResponse> refreshToken(@Valid @RequestBody RefreshTokenRequest request) {
        AuthResponse response = authService.refreshToken(request);
        return ResponseEntity.ok(response);
    }
}
