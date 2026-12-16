package com.utochkin.kafkaproducerforsma.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Тело запроса логина: имя и пароль пользователя.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Запрос на аутентификацию")
public class LoginRequest implements Serializable {

    // Имя пользователя для входа: не пустое, до 255 символов.
    @Schema(description = "Имя пользователя", example = "Sergey", type = "string", maxLength = 255)
    @NotBlank(message = "Имя не должно быть пустым.")
    @Size(max = 255, message = "Длина имени не должна превышать 255 символов.")
    private String name;

    // Пароль для входа: не пустой.
    @Schema(description = "Пароль пользователя", example = "111", type = "string", maxLength = 255)
    @NotBlank(message = "Пароль не должен быть пустым.")
    @Size(max = 255, message = "Длина пароля не должна превышать 255 символов.")
    private String password;
}
