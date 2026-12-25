package com.utochkin.kafkaproducerforsma.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Ответ на успешное удаление сообщения: id сообщения, id чата и признак
 * isDeleted. Валидационных аннотаций нет — ответ собирает сервер.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Ответ на удаление сообщения")
public class DeleteMessageResponse implements Serializable {

    // Идентификатор удалённого сообщения.
    @Schema(description = "Id удалённого сообщения", example = "1", type = "integer", format = "int64")
    private Long messageId;

    // Идентификатор чата, в котором было удалено сообщение.
    @Schema(description = "Id чата", example = "1", type = "integer", format = "int64")
    private Long chatId;

    // Признак успешного удаления; выставляет сервер.
    // Поле названо deleted (а не isDeleted), чтобы Lombok и MapStruct
    // однозначно видели свойство; JSON-имя остаётся isDeleted.
    @JsonProperty(value = "isDeleted")
    @Schema(description = "Признак успешного удаления (выставляет сервер)", example = "true", type = "boolean")
    private boolean deleted;
}
