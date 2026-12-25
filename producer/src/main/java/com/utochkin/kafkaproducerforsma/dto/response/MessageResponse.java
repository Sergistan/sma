package com.utochkin.kafkaproducerforsma.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Ответ с сообщением чата: всё, что нужно клиенту для отображения.
 * Валидационных аннотаций нет — ответ собирает сервер из сущности.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Сообщение чата")
public class MessageResponse implements Serializable {

    // Идентификатор сообщения; назначается БД.
    @Schema(description = "Id сообщения", example = "1", type = "integer", format = "int64")
    private Long id;

    // Идентификатор чата, в котором находится сообщение.
    @Schema(description = "Id чата", example = "1", type = "integer", format = "int64")
    private Long chatId;

    // Текст сообщения.
    @Schema(description = "Текст сообщения", example = "Привет)", type = "string")
    private String text;

    // Имя отправителя; берётся из сущности (сервер не доверяет телу запроса).
    @Schema(description = "Имя отправителя сообщения", example = "Sergey", type = "string")
    private String senderName;

    // Дата и время отправки; не меняется при редактировании сообщения.
    @Schema(description = "Дата и время создания сообщения", example = "2024-01-12 13:56", type = "string", pattern = "yyyy-MM-dd HH:mm")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime sentAt;
}
