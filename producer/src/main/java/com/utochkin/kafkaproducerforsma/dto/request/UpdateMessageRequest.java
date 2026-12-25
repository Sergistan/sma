package com.utochkin.kafkaproducerforsma.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Тело STOMP-фрейма редактирования сообщения: id сообщения и новый текст.
 * Чат берётся из адреса назначения (@DestinationVariable chatId), отправитель —
 * из Principal: редактировать может только автор сообщения в своём чате.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Запрос на редактирование сообщения")
public class UpdateMessageRequest implements Serializable {

    // Идентификатор редактируемого сообщения (обязательно).
    @Schema(description = "Id редактируемого сообщения", example = "1", type = "integer", format = "int64")
    @NotNull(message = "Id сообщения не должен быть null.")
    @Positive(message = "Id сообщения должен быть положительным числом.")
    private Long id;

    // Новый текст сообщения: не пустой, до 255 символов (messages.text varchar(255)).
    @Schema(description = "Новый текст сообщения", example = "Привет, как дела?", type = "string", maxLength = 255)
    @NotBlank(message = "Новый текст сообщения не должен быть пустым.")
    @Size(max = 255, message = "Длина текста не должна превышать 255 символов.")
    private String updatedText;
}
