package com.utochkin.kafkaproducerforsma.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * DTO редактирования сообщения. senderName и isUpdated назначает сервер
 * (отправитель берётся из JWT), клиент шлёт только id и новый текст.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class UpdateMessageDto implements Serializable {

    @NotNull(message = "Message id must be not null.")
    private Long id;

    private Long chatId;

    @NotNull(message = "Updated message must be not null.")
    private String updatedText;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String senderName;

    @JsonProperty(value = "isUpdated", access = JsonProperty.Access.READ_ONLY)
    private boolean isUpdated;
}
