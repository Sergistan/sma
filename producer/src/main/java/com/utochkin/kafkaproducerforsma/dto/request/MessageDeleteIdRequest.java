package com.utochkin.kafkaproducerforsma.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * DTO удаления сообщения: id сообщения и id чата. Флаг isDeleted
 * выставляет сервер в подтверждение успешного удаления.
 */
@AllArgsConstructor
@NoArgsConstructor
@Data
@Builder
@Schema(description = "MessageDeleteIdRequest request/response")
public class MessageDeleteIdRequest implements Serializable {

    @Schema(description = "Id удаляемого сообщения", example = "1", type = "integer")
    private Long idMessage;

    @Schema(description = "Id чата, в котором удаляется сообщение", example = "1", type = "integer")
    private Long idChat;

    @JsonProperty(value = "isDeleted", access = JsonProperty.Access.READ_ONLY)
    @Schema(description = "Признак успешного удаления (выставляет сервер)", example = "true", type = "boolean", accessMode = Schema.AccessMode.READ_ONLY)
    private boolean isDeleted;
}
