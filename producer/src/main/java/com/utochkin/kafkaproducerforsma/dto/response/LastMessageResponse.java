package com.utochkin.kafkaproducerforsma.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Последнее сообщение чата: {"text": "..."}.
 * <p>
 * Отдельный DTO, а не голый текст: все ответы API возвращаются в JSON,
 * чтобы клиенту не приходилось разбирать «то ли JSON, то ли строка».
 * Пустой чат (сообщений ещё нет) отдаёт text = null.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Последнее сообщение чата")
public class LastMessageResponse implements Serializable {

    // Текст последнего сообщения; null — в чате ещё нет сообщений.
    @Schema(description = "Текст последнего сообщения", example = "Привет!", type = "string")
    private String text;
}
