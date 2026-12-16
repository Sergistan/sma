package com.utochkin.kafkaproducerforsma.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * Универсальное тело ошибки API: {"messageError": "..."}.
 * Заполняется ExceptionControllerAdvice по типу исключения.
 */
@Data
@AllArgsConstructor
@Schema(description = "Возвращаемая ошибка")
public class ErrorResponse {

    // Человекочитаемое сообщение об ошибке.
    @Schema(description = "Возвращаемая ошибка", example = "Ошибка", type = "string")
    String messageError;
}
