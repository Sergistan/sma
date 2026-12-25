package com.utochkin.kafkaproducerforsma.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Чат в списке чатов текущего пользователя. Отличается от общего ChatResponse
 * статусом участия самого пользователя: по нему клиент понимает, что чат
 * активен (ACTIVE) или из него выходили (LEFT) и в него можно вернуться.
 * <p>
 * memberIds — активные участники чата: вышедший в список не попадает.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Чат пользователя")
public class MyChatResponse implements Serializable {

    // Идентификатор чата; по нему чат открывается и в него возвращаются.
    @Schema(description = "Id чата", example = "1", type = "integer", format = "int64")
    private Long id;

    // Дата и время создания чата.
    @Schema(description = "Дата и время создания чата", example = "2024-01-12 13:56", type = "string", pattern = "yyyy-MM-dd HH:mm")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    // Текст последнего сообщения (денормализация из Chat.lastMessage);
    // null, пока в чате нет сообщений.
    @Schema(description = "Последнее сообщение в чате", example = "Последнее сообщение в чате", type = "string")
    private String lastMessage;

    // Идентификаторы активных участников чата по возрастанию.
    @Schema(description = "Id активных участников чата", type = "array")
    private List<Long> memberIds;

    // Статус участия текущего пользователя в чате: ACTIVE — он в чате,
    // LEFT — вышел из чата, но может вернуться (POST /chats/{chatId}/members).
    @Schema(description = "Статус участия пользователя в чате", example = "ACTIVE", type = "string")
    private ParticipantStatus status;
}
