package com.utochkin.kafkaproducerforsma.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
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
public class MessageDeleteIdRequest implements Serializable {
   private Long idMessage;
   private Long idChat;
    @JsonProperty(value = "isDeleted", access = JsonProperty.Access.READ_ONLY)
    private boolean isDeleted;
}
