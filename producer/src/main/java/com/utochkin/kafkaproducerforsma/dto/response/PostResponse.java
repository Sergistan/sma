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
 * Ответ с данными поста. Внутренних полей (имя объекта картинки в хранилище,
 * eventId события) здесь нет — они живут только в Kafka-событии
 * PostCreatedOrChangeEvent. imageLink перевыпускается при каждой выдаче, потому что
 * presigned-ссылка протухает.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Пост")
public class PostResponse implements Serializable {

    // Идентификатор поста; назначается БД.
    @Schema(description = "Id поста", example = "1", type = "integer", format = "int64")
    private Long id;

    // Короткое описание поста.
    @Schema(description = "Описание поста", example = "Описание", type = "string")
    private String description;

    // Текст поста.
    @Schema(description = "Сообщение поста", example = "Сообщение", type = "string")
    private String message;

    // Свежая presigned-ссылка на картинку; null, если картинки нет.
    @Schema(description = "Ссылка на загруженную картинку", type = "string")
    private String imageLink;

    // Дата и время создания/изменения поста.
    @Schema(description = "Дата и время создания(изменения) поста", example = "2024-01-12 13:56", type = "string", pattern = "yyyy-MM-dd HH:mm")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    // Имя автора поста.
    @Schema(description = "Имя автора поста", example = "Sergey", type = "string")
    private String authorName;
}
