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
 * Тело STOMP-фрейма удаления сообщения: id сообщения.
 * Чат берётся из адреса назначения (@DestinationVariable chatId), отправитель —
 * из Principal: удалить может только автор сообщения в своём чате.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Запрос на удаление сообщения")
public class DeleteMessageRequest implements Serializable {

    // Идентификатор удаляемого сообщения (обязательно).
    @Schema(description = "Id удаляемого сообщения", example = "1", type = "integer", format = "int64")
    @NotNull(message = "Id сообщения не должен быть null.")
    @Positive(message = "Id сообщения должен быть положительным числом.")
    private Long messageId;
}
