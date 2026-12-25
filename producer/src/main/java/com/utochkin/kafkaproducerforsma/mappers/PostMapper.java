package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import com.utochkin.kafkaproducerforsma.models.Post;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

import java.time.LocalDateTime;

/**
 * Маппер постов. createdAt выставляется здесь при создании сущности,
 * authorName при ответе берётся из связанного пользователя.
 * imageLink не хранится в сущности: presigned-ссылка протухает, поэтому её
 * генерирует сервис при каждой выдаче (и для ответа, и для Kafka-события).
 */
@Mapper(componentModel = "spring", imports = {
        LocalDateTime.class
})
public interface PostMapper {

    // Сущность -> ответ; имя автора достаётся из post.user, ссылку на картинку
    // проставляет сервис.
    //
    // post.getUser() может быть null: у поста удалённого автора user_id
    // обнуляется (FK ON DELETE SET NULL). Без проверки на null такое выражение
    // роняло бы весь ответ 500-м — вместе со всей лентой, где есть такой пост.
    @Mapping(target = "authorName", expression = "java(post.getUser() == null ? null : post.getUser().getName())")
    @Mapping(target = "imageLink", ignore = true)
    PostResponse toResponse(Post post);

    // Сущность -> Kafka-событие: в отличие от ответа, событие несёт внутреннее
    // имя объекта картинки (imageName) и eventId для дедупликации в consumer'е.
    // Автор здесь тоже может отсутствовать (удалённый пользователь) — та же
    // проверка на null, что и в toResponse.
    @Mapping(target = "authorName", expression = "java(post.getUser() == null ? null : post.getUser().getName())")
    @Mapping(target = "imageLink", ignore = true)
    @Mapping(target = "eventId", ignore = true)
    PostCreatedOrChangeEvent toEvent(Post post);

    // Запрос -> сущность; пользователь и картинка назначаются в сервисе.
    // id игнорируется: пост не может получить id из запроса клиента —
    // иначе createPost сохранил бы сущность поверх существующей.
    @Mapping(target = "createdAt", expression = "java(LocalDateTime.now())")
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "imageName", ignore = true)
    @Mapping(target = "user", ignore = true)
    Post toEntity(PostRequest request);

    // Правка поста: переносит текст запроса в существующую сущность.
    // id, user, createdAt и imageName не затрагиваются: картинку меняет только
    // сервис, а created_at при правке не сбрасывается, иначе пост «прыгал» бы.
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "imageName", ignore = true)
    @Mapping(target = "user", ignore = true)
    void update(@MappingTarget Post post, PostRequest request);

}
