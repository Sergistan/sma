package com.utochkin.kafkaproducerforsma.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Тело STOMP-фрейма отправки сообщения: только текст.
 * Чат берётся из адреса назначения (@DestinationVariable chatId), отправитель —
 * из аутентифицированного Principal, поэтому клиент не может подменить ни то,
 * ни другое.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Запрос на отправку сообщения в чат")
public class SendMessageRequest implements Serializable {

    // Текст сообщения: не пустой, до 255 символов (messages.text varchar(255)).
    @Schema(description = "Текст сообщения", example = "Привет)", type = "string", maxLength = 255)
    @NotBlank(message = "Текст не должен быть пустым.")
    @Size(max = 255, message = "Длина текста не должна превышать 255 символов.")
    private String text;
}
