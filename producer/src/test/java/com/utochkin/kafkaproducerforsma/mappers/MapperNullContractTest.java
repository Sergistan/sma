package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

/**
 * Контракт мапперов на null-входе.
 *
 * MapStruct по умолчанию не мапит null: метод возвращает null, если
 * источник null, а частичное обновление (update) не трогает цель, если
 * запрос null. Это защита от NPE в сервисах, которые зовут маппер
 * с результатом Optional-поиска, — контракт стоит зафиксировать.
 */
class MapperNullContractTest {

    private final PostMapper postMapper = Mappers.getMapper(PostMapper.class);
    private final ChatMapper chatMapper = Mappers.getMapper(ChatMapper.class);
    private final UserMapper userMapper = Mappers.getMapper(UserMapper.class);
    private final MessageMapper messageMapper = Mappers.getMapper(MessageMapper.class);

    // Null-источник -> null-результат во всех методах маппера постов: сервис
    // зовёт маппер с результатом Optional-поиска, поэтому null не должен
    // приводить к NPE.
    @Test
    void postMapperReturnsNullForNullSource() {
        Assertions.assertNull(postMapper.toResponse(null));
        Assertions.assertNull(postMapper.toEvent(null));
        Assertions.assertNull(postMapper.toEntity(null));
    }

    // Обновление поста с null-запросом ничего не меняет: целевой пост
    // сохраняет прежний текст.
    @Test
    void postMapperUpdateIgnoresNullRequest() {
        Post post = Post.builder().id(1L).description("Описание").build();

        postMapper.update(post, null);

        Assertions.assertEquals("Описание", post.getDescription());
    }

    // Null-источник -> null-результат во всех методах маппера чатов: сервис
    // зовёт маппер с результатом Optional-поиска, поэтому null не должен
    // приводить к NPE.
    @Test
    void chatMapperReturnsNullForNullSource() {
        Assertions.assertNull(chatMapper.toResponse(null));
        Assertions.assertNull(chatMapper.toListResponse(null));
        Assertions.assertNull(chatMapper.toMyResponse(null, null));
    }

    // У toMyResponse проверка на null у MapStruct общая на все параметры:
    // null возвращается только когда не заданы и чат, и статус — иначе метод
    // упал бы с NPE на выражении memberIds.
    @Test
    void chatMapperToMyResponseWithNullChatAndStatusDoesNotThrow() {
        MyChatResponse response = chatMapper.toMyResponse(null, ParticipantStatus.ACTIVE);

        Assertions.assertNotNull(response);
        Assertions.assertEquals(ParticipantStatus.ACTIVE, response.getStatus());
        Assertions.assertNull(response.getMemberIds());
    }

    // Null-источник -> null-результат во всех методах маппера пользователей:
    // сервис зовёт маппер с результатом Optional-поиска, поэтому null не
    // должен приводить к NPE.
    @Test
    void userMapperReturnsNullForNullSource() {
        Assertions.assertNull(userMapper.toResponse(null));
        Assertions.assertNull(userMapper.toEntity(null));
        Assertions.assertNull(userMapper.toListResponse(null));
    }

    // Null-источник -> null-результат во всех методах маппера сообщений:
    // сервис зовёт маппер с результатом Optional-поиска, поэтому null не
    // должен приводить к NPE.
    @Test
    void messageMapperReturnsNullForNullSource() {
        Assertions.assertNull(messageMapper.toMessage(null, null, null));
        Assertions.assertNull(messageMapper.toResponse(null));
        Assertions.assertNull(messageMapper.toUpdateResponse(null));
        Assertions.assertNull(messageMapper.toListResponse(null));
    }

    // Обновление сообщения с null-запросом оставляет сообщение как есть —
    // маппер возвращает ту же сущность, без изменений.
    @Test
    void messageMapperUpdateIgnoresNullRequest() {
        Message message = Message.builder().id(1L).text("Текст").build();

        Message result = messageMapper.update(message, null);

        Assertions.assertSame(message, result);
        Assertions.assertEquals("Текст", result.getText());
    }

    // Частичные источники у toMessage не роняют маппинг: собирается
    // сообщение из того, что передали.
    @Test
    void messageMapperBuildsMessageFromPartialSource() {
        User sender = User.builder().id(1L).name("Sergey").build();
        Chat chat = Chat.builder().id(2L).build();

        Message message = messageMapper.toMessage(null, sender, chat);

        Assertions.assertNotNull(message);
        Assertions.assertSame(sender, message.getSender());
        Assertions.assertSame(chat, message.getChat());
    }
}
