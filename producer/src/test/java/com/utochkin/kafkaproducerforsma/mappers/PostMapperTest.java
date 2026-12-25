package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.common.entity.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.LocalDateTime;

/**
 * Юнит-тесты генерируемой MapStruct-реализации маппера постов. Главный
 * контракт — update: правка переносит только текст запроса, служебные поля
 * (id, createdAt, imageName, user) остаются нетронутыми — иначе created_at
 * сбрасывался бы при каждой правке и пост «прыгал» в начало ленты.
 * <p>
 * Отдельно проверяется разница между ответом и Kafka-событием: ответ несёт
 * ссылку на картинку (её выдаёт сервис), а событие — внутреннее имя объекта
 * в хранилище. Ссылка в событии игнорируется: presigned-ссылка протухает,
 * consumer получает имя и строит ссылку у себя.
 */
class PostMapperTest {

    private final PostMapper postMapper = Mappers.getMapper(PostMapper.class);

    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2024, 1, 1, 10, 0);

    // Правка поста переносит только текст запроса: служебные поля (id,
    // createdAt, imageName, user) остаются прежними — иначе created_at
    // сбрасывался бы при каждой правке и пост «прыгал» в начало ленты.
    @Test
    void updateCopiesTextAndKeepsServiceFields() {
        User author = User.builder().id(1L).name("Sergey").build();
        LocalDateTime createdAt = LocalDateTime.of(2024, 1, 1, 10, 0);
        Post post = Post.builder()
                .id(1L)
                .description("Старое описание")
                .message("Старое сообщение")
                .createdAt(createdAt)
                .imageName("old-image.png")
                .user(author)
                .build();

        postMapper.update(post, PostRequest.builder()
                .description("Новое описание")
                .message("Новое сообщение")
                .build());

        Assertions.assertEquals("Новое описание", post.getDescription());
        Assertions.assertEquals("Новое сообщение", post.getMessage());
        Assertions.assertEquals(1L, post.getId());
        Assertions.assertEquals(createdAt, post.getCreatedAt());
        Assertions.assertEquals("old-image.png", post.getImageName());
        Assertions.assertEquals(author, post.getUser());
    }

    // Создание: createdAt назначает маппер, а служебные поля (id, imageName,
    // user) остаются пустыми — их проставит сервис и БД.
    @Test
    void toEntitySetsCreatedAtAndLeavesServiceFieldsNull() {
        Post post = postMapper.toEntity(PostRequest.builder()
                .description("Description")
                .message("Message")
                .build());

        Assertions.assertNotNull(post.getCreatedAt());
        Assertions.assertEquals("Description", post.getDescription());
        Assertions.assertEquals("Message", post.getMessage());
        Assertions.assertNull(post.getId());
        Assertions.assertNull(post.getImageName());
        Assertions.assertNull(post.getUser());
    }

    // Ответ: имя автора берётся из связанного пользователя, а ссылка на
    // картинку не заполняется — её выдаёт сервис (presigned-ссылка протухает).
    @Test
    void toResponseMapsAuthorNameAndLeavesImageLinkToService() {
        Post post = Post.builder()
                .id(1L)
                .description("Description")
                .message("Message")
                .createdAt(CREATED_AT)
                .imageName("image.png")
                .user(User.builder().id(1L).name("Sergey").build())
                .build();

        PostResponse response = postMapper.toResponse(post);

        Assertions.assertEquals(1L, response.getId());
        Assertions.assertEquals("Description", response.getDescription());
        Assertions.assertEquals("Message", response.getMessage());
        Assertions.assertEquals(CREATED_AT, response.getCreatedAt());
        Assertions.assertEquals("Sergey", response.getAuthorName());
        Assertions.assertNull(response.getImageLink());
    }

    // Kafka-событие: несёт внутреннее имя картинки (imageName), но не ссылку;
    // eventId (для дедупликации у consumer'а) выдаёт сервис.
    @Test
    void toEventCarriesImageNameAndIgnoresLinkAndEventId() {
        Post post = Post.builder()
                .id(1L)
                .description("Description")
                .message("Message")
                .createdAt(CREATED_AT)
                .imageName("image.png")
                .user(User.builder().id(1L).name("Sergey").build())
                .build();

        PostCreatedOrChangeEvent event = postMapper.toEvent(post);

        Assertions.assertEquals(1L, event.getId());
        Assertions.assertEquals("Description", event.getDescription());
        Assertions.assertEquals("Message", event.getMessage());
        Assertions.assertEquals(CREATED_AT, event.getCreatedAt());
        Assertions.assertEquals("Sergey", event.getAuthorName());
        Assertions.assertEquals("image.png", event.getImageName());
        Assertions.assertNull(event.getImageLink());
        Assertions.assertNull(event.getEventId());
    }
}
