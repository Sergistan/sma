package com.utochkin.kafkaproducerforsma.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Ответ с данными чата. Валидационных аннотаций нет: ответ собирает сервер,
 * а состав участников меняется — например, после выхода пользователя из чата
 * в memberIds останется один id, и это штатное состояние, а не ошибка.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Чат")
public class ChatResponse implements Serializable {

    // Идентификатор чата; назначается БД.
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

    // Идентификаторы участников чата по возрастанию: от 0 до 2 значений. Только активные
    // (ACTIVE): вышедший из чата (LEFT) в список не попадает — он теряет
    // доступ к чату, но остаётся его участником.
    @Schema(description = "Id активных участников чата", type = "array")
    private List<Long> memberIds;
}
