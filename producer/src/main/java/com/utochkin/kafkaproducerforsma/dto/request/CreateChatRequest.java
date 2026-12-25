package com.utochkin.kafkaproducerforsma.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Тело запроса на создание чата: id двух участников.
 * Один из них обязан быть текущим пользователем, второй — его другом
 * (проверяет ChatServiceImpl.createChat).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Запрос на создание чата")
public class CreateChatRequest implements Serializable {

    // Идентификатор первого участника чата (обязательно).
    @Schema(description = "Id первого пользователя в чате", example = "1", type = "integer", format = "int64")
    @NotNull(message = "FirstUserId не должен быть null.")
    @Positive(message = "FirstUserId должен быть положительным числом.")
    private Long firstUserId;

    // Идентификатор второго участника чата (обязательно).
    @Schema(description = "Id второго пользователя в чате", example = "2", type = "integer", format = "int64")
    @NotNull(message = "SecondUserId не должен быть null.")
    @Positive(message = "SecondUserId должен быть положительным числом.")
    private Long secondUserId;
}
