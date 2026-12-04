package com.utochkin.common.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.validator.constraints.Length;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Общий контракт события «пост создан/обновлён» между producer и consumer.
 * Живёт в модуле common, чтобы обе стороны использовали один и тот же класс
 * и десериализация в Kafka не зависела от совпадения пакетов.
 *
 * Поля id/imageLink/imageName/createdAt/authorName без @JsonProperty(READ_ONLY):
 * «только для чтения» раньше вырезало их при ДЕсериализации в consumer'е —
 * Kafka-событие теряло ссылку на картинку и дату, и письмо приходило без них.
 * Вместо Jackson-запрета серверные поля контролируются на стороне producer'а:
 * id игнорируется PostMapper.toEntity, imageName/createdAt перезаписываются
 * сервисом, imageLink/authorName/eventId назначает только сервер.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Schema(description = "PostDto request/response")
public class PostDto implements Serializable {

    @Schema(description = "Id поста", example = "1", type = "integer", accessMode = Schema.AccessMode.READ_ONLY)
    private Long id;

    @Schema(description = "Описание поста", example = "Description", type = "string")
    @NotNull(message = "Description must be not null.")
    @Length(max = 255,
            message = "Description length must be smaller than 255 symbols.")
    private String description;

    @Schema(description = "Сообщение поста", example = "Message", type = "string")
    @NotNull(message = "Message must be not null.")
    @Length(max = 255,
            message = "Message length must be smaller than 255 symbols.")
    private String message;

    @Schema(description = "Ссылка на загруженную картинку", example = "http://localhost:9000/images/325c0226-8acb-41ad-a214-40ff773b35bc%3A%20%3C2024-01-11T16%3A35%3A05.852513900%3E%20image_name.jpeg?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential=rustfsadmin%2F20240111%2Fus-east-1%2Fs3%2Faws4_request&X-Amz-Date=20240111T133505Z&X-Amz-Expires=604800&X-Amz-SignedHeaders=host&X-Amz-Signature=ccdb4e6f980e323932d98dc5ae6ab6ba04925f7fb5fe113afa76b64df71bd92d",
            type = "string",requiredMode = Schema.RequiredMode.NOT_REQUIRED, accessMode = Schema.AccessMode.READ_ONLY)
    @Length(max = 512,
            message = "ImageLink length must be smaller than 512 symbols.")
    private String imageLink;

    // Внутренний транспорт: имя объекта в RustFS, по которому сервер генерирует
    // imageLink. Клиенту для отображения картинки достаточно imageLink.
    @Schema(description = "Внутреннее имя объекта картинки в хранилище (сервер использует его для генерации imageLink)",
            example = "325c0226-8acb-41ad-a214-40ff773b35bc: <2024-01-11T16:35:05.852513900> image_name.jpeg",
            type = "string", requiredMode = Schema.RequiredMode.NOT_REQUIRED, accessMode = Schema.AccessMode.READ_ONLY)
    @Length(max = 255,
            message = "ImageName length must be smaller than 255 symbols.")
    private String imageName;

    @Schema(description = "Дата и время создания(изменения) поста", example = "2024-01-12 13:56", type = "string", pattern = "yyyy-MM-dd HH:mm", accessMode = Schema.AccessMode.READ_ONLY)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    @Schema(description = "Имя автора поста", example = "Sergey", type = "string", accessMode = Schema.AccessMode.READ_ONLY)
    @Length(max = 255, message = "authorName length must be smaller than 255 symbols.")
    private String authorName;

    @Schema(description = "Идентификатор события (UUID из outbox): по нему consumer отличает повторы доставки от новых постов; назначается только сервером, в запросах игнорируется", example = "7fa3c6f2-8dee-4eff-aa0b-48e4f4a4c0ef", type = "string", requiredMode = Schema.RequiredMode.NOT_REQUIRED, accessMode = Schema.AccessMode.READ_ONLY)
    private String eventId;
}
