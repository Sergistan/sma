package com.utochkin.common.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Контракт события «пост создан или изменён» между producer и consumer.
 * Живёт в модуле common, чтобы обе стороны использовали один и тот же класс
 * и десериализация в Kafka не зависела от совпадения пакетов.
 * <p>
 * Это НЕ тело HTTP-запроса и НЕ тело HTTP-ответа: событие собирает только
 * producer (PostMapper.toEvent), поэтому валидационных аннотаций и Swagger-
 * описаний здесь нет — все поля назначает сервер. В отличие от прежнего
 * PostDto, наружу в REST этот класс не отдаётся, и внутренние поля
 * (imageName, eventId) не утекают в публичный API.
 * <p>
 * Событие одно и то же для создания и правки поста: подписчики автора
 * получают письмо в обоих случаях, поэтому различать их незачем — отличается
 * только содержимое полей description/message/imageLink.
 * <p>
 * Имена полей сохранены прежними: payload'ы, уже лежащие в outbox и в топике,
 * десериализуются в этот класс без миграции.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PostCreatedOrChangeEvent implements Serializable {

    // Идентификатор поста; назначается БД.
    private Long id;

    // Короткое описание поста.
    private String description;

    // Текст поста.
    private String message;

    // Ссылка Presigned на картинку: генерируется сервером заново при каждой
    // выдаче, потому что у ссылки ограниченный срок жизни.
    private String imageLink;

    // Внутренний транспорт: имя объекта в RustFS, по которому сервер генерирует
    // imageLink. Клиенту для отображения картинки достаточно imageLink.
    private String imageName;

    // Дата и время создания/изменения поста; назначает только сервер.
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    // Имя автора поста; заполняет сервер из сущности User.
    private String authorName;

    // Идентификатор события (UUID) из outbox: по нему consumer отличает
    // повторы доставки от новых постов; назначается только сервером
    // (OutboxService.append).
    private String eventId;
}
