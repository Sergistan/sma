package com.utochkin.kafkaproducerforsma.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Ответ на login/refresh: id и имя пользователя + пара токенов
 * (короткоживущий accessToken и refreshToken на 30 дней).
 * Валидационных аннотаций нет: ответ собирает сервер, а Bean Validation
 * на телах ответов не применяется.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Пара токенов аутентификации")
public class TokenResponse implements Serializable {

    // Идентификатор залогиненного пользователя.
    @Schema(description = "Id пользователя", example = "1", type = "integer", format = "int64")
    private Long id;

    // Имя залогиненного пользователя.
    @Schema(description = "Имя пользователя", example = "Sergey", type = "string")
    private String name;

    // Короткоживущий токен аутентификации для заголовка Authorization.
    @Schema(description = "Токен аутентификации", type = "string")
    private String accessToken;

    // Refresh-токен (30 дней) для перевыпуска accessToken.
    @Schema(description = "Токен обновления токена аутентификации", type = "string")
    private String refreshToken;
}
