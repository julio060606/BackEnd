package com.chasquifly.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Actualización de datos de contacto del usuario autenticado (ej. celular para alertas SMS)")
public class UpdateUserProfileRequest {

    @Size(min = 2, max = 100, message = "El nombre debe tener entre 2 y 100 caracteres")
    private String firstName;

    @Size(min = 2, max = 100, message = "El apellido debe tener entre 2 y 100 caracteres")
    private String lastName;

    @Size(max = 20, message = "El celular no puede exceder los 20 caracteres")
    @Schema(description = "Número celular para recibir notificaciones SMS en tiempo real", example = "+51987654321")
    private String phone;
}
