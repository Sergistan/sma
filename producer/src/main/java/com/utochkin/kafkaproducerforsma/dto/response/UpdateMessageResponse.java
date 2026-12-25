package com.utochkin.kafkaproducerforsma.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Ответ на успешное редактирование сообщения: id, чат, новый текст,
 * отправитель и признак isUpdated. Валидационных аннотаций нет — ответ
 * собирает сервер.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Ответ на редактирование сообщения")
public class UpdateMessageResponse implements Serializable {

    // Идентификатор отредактированного сообщения.
    @Schema(description = "Id отредактированного сообщения", example = "1", type = "integer", format = "int64")
    private Long id;

    // Идентификатор чата, в котором находится сообщение.
    @Schema(description = "Id чата", example = "1", type = "integer", format = "int64")
    private Long chatId;

    // Новый текст сообщения.
    @Schema(description = "Новый текст сообщения", example = "Привет, как дела?", type = "string")
    private String updatedText;

    // Имя отправителя; берётся из сущности.
    @Schema(description = "Имя отправителя сообщения", example = "Sergey", type = "string")
    private String senderName;

    // Признак успешного редактирования; выставляет сервер.
    // Поле названо updated (а не isUpdated), чтобы MapStruct и Lombok
    // однозначно видели свойство; JSON-имя остаётся isUpdated.
    @JsonProperty(value = "isUpdated")
    @Schema(description = "Признак успешного редактирования (выставляет сервер)", example = "true", type = "boolean")
    private boolean updated;
}
