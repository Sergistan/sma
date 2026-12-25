package com.utochkin.kafkaproducerforsma.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * Оборачивает идентификатор отдельной сущности: {"id": 1}.
 * Используется в теле ответа вместо простого числа.
 */
@Data
@AllArgsConstructor
@Schema(description = "Id сущности")
public class IdResponse {

    // Идентификатор сущности.
    @Schema(description = "Id сущности", example = "1", type = "integer")
    Long id;
}
