package com.utochkin.kafkaproducerforsma.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Тело запроса регистрации: имя, пароль и электронная почта.
 * Пароль существует только в этом запросе — наружу он не отдаётся
 * (в UserResponse такого поля нет), в БД лежит BCrypt-хеш.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Запрос на регистрацию пользователя")
public class RegisterRequest implements Serializable {

    // Имя пользователя (логин): не пустое, до 255 символов (users.name varchar(255)).
    @Schema(description = "Имя пользователя", example = "Sergey", type = "string", maxLength = 255)
    @NotBlank(message = "Имя не должно быть пустым.")
    @Size(max = 255, message = "Длина имени не должна превышать 255 символов.")
    private String name;

    // Пароль: не пустой; в БД хранится только хеш (users.password varchar(255)).
    @Schema(description = "Пароль пользователя", example = "111", type = "string", maxLength = 255)
    @NotBlank(message = "Пароль не должен быть пустым.")
    @Size(max = 255, message = "Длина пароля не должна превышать 255 символов.")
    private String password;

    // Электронная почта: не пустая, формат email, до 255 символов (users.email varchar(255)).
    @Schema(description = "Электронная почта пользователя", example = "Sergey@gmail.com", type = "string", maxLength = 255)
    @NotBlank(message = "Email не должен быть пустым.")
    @Email(message = "Email должен быть корректным адресом электронной почты.")
    @Size(max = 255, message = "Длина email не должна превышать 255 символов.")
    private String email;
}
