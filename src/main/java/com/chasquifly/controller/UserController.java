package com.chasquifly.controller;

import com.chasquifly.dto.common.ApiResponse;
import com.chasquifly.dto.user.UpdateUserProfileRequest;
import com.chasquifly.dto.user.UserProfileDto;
import com.chasquifly.security.UserPrincipal;
import com.chasquifly.service.UserProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Controlador REST para consultar y actualizar el perfil del usuario autenticado
 * (incluyendo su número celular para notificaciones SMS en tiempo real).
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@SecurityRequirement(name = "BearerAuth")
@Tag(name = "2. Perfil de Usuario", description = "Consulta y actualización de datos del usuario autenticado")
public class UserController {

    private final UserProfileService userProfileService;

    @GetMapping("/me")
    @Operation(summary = "Obtener mi perfil", description = "Retorna los datos de cuenta (correo, celular) y contadores de viajes y alertas.")
    public ResponseEntity<UserProfileDto> getMyProfile(@AuthenticationPrincipal UserPrincipal currentUser) {
        return ResponseEntity.ok(userProfileService.getMyProfile(currentUser.getId()));
    }

    @PatchMapping("/me")
    @Operation(summary = "Actualizar mi perfil", description = "Permite actualizar nombres y número celular registrado para recibir alertas SMS.")
    public ResponseEntity<ApiResponse<UserProfileDto>> updateMyProfile(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @Valid @RequestBody UpdateUserProfileRequest request) {
        UserProfileDto updated = userProfileService.updateMyProfile(currentUser.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok(updated, "Perfil actualizado correctamente"));
    }
}
