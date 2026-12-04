package com.utochkin.kafkaproducerforsma.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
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
@Schema(description = "UpdateMessageDto request/response")
public class UpdateMessageDto implements Serializable {

    @NotNull(message = "Message id must be not null.")
    @Schema(description = "Id редактируемого сообщения", example = "1", type = "integer")
    private Long id;

    @Schema(description = "Id чата, в котором находится сообщение", example = "1", type = "integer")
    private Long chatId;

    @NotNull(message = "Updated message must be not null.")
    @Schema(description = "Новый текст сообщения", example = "Привет, как дела?", type = "string")
    private String updatedText;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @Schema(description = "Имя отправителя (назначает сервер из JWT)", example = "Sergey", type = "string", accessMode = Schema.AccessMode.READ_ONLY)
    private String senderName;

    @JsonProperty(value = "isUpdated", access = JsonProperty.Access.READ_ONLY)
    @Schema(description = "Признак успешного редактирования (выставляет сервер)", example = "true", type = "boolean", accessMode = Schema.AccessMode.READ_ONLY)
    private boolean isUpdated;
}
