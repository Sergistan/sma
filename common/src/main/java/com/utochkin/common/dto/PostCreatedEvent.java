package com.utochkin.common.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Контракт события «пост создан/обновлён» между producer и consumer.
 * Живёт в модуле common, чтобы обе стороны использовали один и тот же класс
 * и десериализация в Kafka не зависела от совпадения пакетов.
 *
 * Это НЕ тело HTTP-запроса и не тело HTTP-ответа: событие собирает только
 * producer (PostMapper.toEvent), поэтому валидационных аннотаций здесь нет —
 * все поля назначает сервер. В отличие от прежнего PostDto, наружу в REST
 * этот класс не отдаётся, и внутренние поля (imageName, eventId) не утекают
 * в публичный API.
 *
 * Имена полей сохранены прежними: payload'ы, уже лежащие в outbox и в топике,
 * десериализуются в этот класс без миграции.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Schema(description = "Событие о созданном/изменённом посте (Kafka-контракт)")
public class PostCreatedEvent implements Serializable {

    // Идентификатор поста; назначается БД.
    @Schema(description = "Id поста", example = "1", type = "integer", format = "int64")
    private Long id;

    // Короткое описание поста.
    @Schema(description = "Описание поста", example = "Описание", type = "string")
    private String description;

    // Текст поста.
    @Schema(description = "Сообщение поста", example = "Сообщение", type = "string")
    private String message;

    // Ссылка Presigned на картинку: генерируется сервером заново при каждой
    // выдаче, потому что у ссылки ограниченный срок жизни.
    @Schema(description = "Ссылка на загруженную картинку", type = "string")
    private String imageLink;

    // Внутренний транспорт: имя объекта в RustFS, по которому сервер генерирует
    // imageLink. Клиенту для отображения картинки достаточно imageLink.
    @Schema(description = "Внутреннее имя объекта картинки в хранилище", type = "string")
    private String imageName;

    // Дата и время создания/изменения поста; назначает только сервер.
    @Schema(description = "Дата и время создания(изменения) поста", example = "2024-01-12 13:56", type = "string", pattern = "yyyy-MM-dd HH:mm")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    // Имя автора поста; заполняет сервер из сущности User.
    @Schema(description = "Имя автора поста", example = "Sergey", type = "string")
    private String authorName;

    // Идентификатор события (UUID) из outbox: по нему consumer отличает
    // повторы доставки от новых постов; назначается только сервером
    // (OutboxService.append).
    @Schema(description = "Идентификатор события (UUID из outbox)", example = "7fa3c6f2-8dee-4eff-aa0b-48e4f4a4c0ef", type = "string")
    private String eventId;
}
