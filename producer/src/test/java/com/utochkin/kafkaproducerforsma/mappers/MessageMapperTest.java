package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.kafkaproducerforsma.dto.request.SendMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.UpdateMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UpdateMessageResponse;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Регрессионные тесты маппера сообщений: раньше sentAt при чтении и
 * обновлении перезаписывался текущим временем (LocalDateTime.now()).
 * Проверяются также контракты создания сообщения (время ставит маппер,
 * отправителя и чат передаёт сервис) и null-стратегия обновления: пустое
 * поле запроса не затирает значение сущности.
 */
class MessageMapperTest {

    private final MessageMapper messageMapper = Mappers.getMapper(MessageMapper.class);

    private static final LocalDateTime SENT_AT = LocalDateTime.of(2024, 1, 12, 13, 56);

    // При чтении сообщения sentAt берётся из сущности, а не генерируется
    // заново — иначе время отправки в истории чата врало бы клиенту.
    @Test
    void toResponseMapsSentAtFromEntity() {
        LocalDateTime sentAt = LocalDateTime.of(2024, 1, 12, 13, 56);
        Message message = Message.builder()
                .id(1L)
                .text("Text")
                .sentAt(sentAt)
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();

        MessageResponse response = messageMapper.toResponse(message);

        Assertions.assertEquals(sentAt, response.getSentAt());
        Assertions.assertEquals("Sergey", response.getSenderName());
        Assertions.assertEquals(1L, response.getChatId());
        Assertions.assertEquals(1L, response.getId());
        Assertions.assertEquals("Text", response.getText());
    }

    // Создание сообщения: время проставляет маппер, отправителя и чат
    // передаёт сервис, id назначает БД.
    @Test
    void toMessageSetsSentAtAndTakesSenderAndChat() {
        SendMessageRequest request = SendMessageRequest.builder().text("Text").build();
        User sender = User.builder().id(1L).name("Sergey").build();
        Chat chat = Chat.builder().id(2L).build();

        Message message = messageMapper.toMessage(request, sender, chat);

        Assertions.assertEquals("Text", message.getText());
        Assertions.assertNotNull(message.getSentAt());
        Assertions.assertNull(message.getId());
        Assertions.assertSame(sender, message.getSender());
        Assertions.assertSame(chat, message.getChat());
    }

    // Редактирование текста не должно менять исходное время создания —
    // иначе сообщение «прыгало» бы в истории чата.
    @Test
    void updatePreservesOriginalSentAt() {
        LocalDateTime sentAt = LocalDateTime.of(2024, 1, 12, 13, 56);
        Message message = Message.builder()
                .id(1L)
                .text("Старый текст")
                .sentAt(sentAt)
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();
        UpdateMessageRequest request = new UpdateMessageRequest(1L, "Новый текст");

        Message updated = messageMapper.update(message, request);

        Assertions.assertEquals("Новый текст", updated.getText());
        Assertions.assertEquals(sentAt, updated.getSentAt());
        // Служебные поля правкой не трогаются: id остаётся прежним, а отправитель
        // и чат — те же объекты.
        Assertions.assertEquals(1L, updated.getId());
        Assertions.assertSame(message.getSender(), updated.getSender());
        Assertions.assertSame(message.getChat(), updated.getChat());
    }

    // Null-стратегия маппера: пустое поле запроса не затирает значение
    // сущности (текст остаётся прежним, время — тоже).
    @Test
    void updateKeepsEntityValuesWhenRequestTextIsNull() {
        Message message = Message.builder()
                .id(1L)
                .text("Старый текст")
                .sentAt(SENT_AT)
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();
        UpdateMessageRequest request = new UpdateMessageRequest(1L, null);

        Message updated = messageMapper.update(message, request);

        Assertions.assertEquals("Старый текст", updated.getText());
        Assertions.assertEquals(SENT_AT, updated.getSentAt());
        // Маппер правит сущность на месте и возвращает её же.
        Assertions.assertSame(message, updated);
    }

    // Ответ на редактирование: текст и данные сообщения из сущности, а
    // признак успеха (updated) выставляет сервис — маппер его не трогает.
    @Test
    void toUpdateResponseMapsTextAndLeavesUpdatedFlagToService() {
        Message message = Message.builder()
                .id(1L)
                .text("Новый текст")
                .sentAt(SENT_AT)
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(2L).build())
                .build();

        UpdateMessageResponse response = messageMapper.toUpdateResponse(message);

        Assertions.assertEquals(1L, response.getId());
        Assertions.assertEquals("Новый текст", response.getUpdatedText());
        Assertions.assertEquals("Sergey", response.getSenderName());
        Assertions.assertEquals(2L, response.getChatId());
        Assertions.assertFalse(response.isUpdated());
    }

    // Список сообщений маппится в список ответов по одному в один: количество
    // и порядок сохраняются, иначе история чата потеряет сообщения.
    @Test
    void toListResponseMapsEveryMessage() {
        Message first = Message.builder()
                .id(1L)
                .text("First")
                .sentAt(SENT_AT)
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();
        Message second = Message.builder()
                .id(2L)
                .text("Second")
                .sentAt(SENT_AT)
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();

        List<MessageResponse> responses = messageMapper.toListResponse(List.of(first, second));

        Assertions.assertEquals(2, responses.size());
        Assertions.assertEquals("First", responses.get(0).getText());
        Assertions.assertEquals(2L, responses.get(1).getId());
        Assertions.assertEquals("Second", responses.get(1).getText());
    }

    // Незаполненные поля сообщения (id, текст, время) в ответ не попадают:
    // маппер пропускает null-поля, а не роняет маппинг.
    @Test
    void toResponseSkipsNullFieldsOfMessage() {
        Message message = Message.builder()
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();

        MessageResponse response = messageMapper.toResponse(message);

        Assertions.assertNull(response.getId());
        Assertions.assertNull(response.getText());
        Assertions.assertNull(response.getSentAt());
        // Обязательные связи (отправитель, чат) мапятся всегда.
        Assertions.assertEquals("Sergey", response.getSenderName());
        Assertions.assertEquals(1L, response.getChatId());
    }

    // Тот же контракт для ответа на редактирование: незаполненный id не мешает
    // маппингу, ответ собирается из тех полей, которые заполнены.
    @Test
    void toUpdateResponseSkipsNullId() {
        Message message = Message.builder()
                .text("Text")
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();

        UpdateMessageResponse response = messageMapper.toUpdateResponse(message);

        Assertions.assertNull(response.getId());
        Assertions.assertEquals("Text", response.getUpdatedText());
    }

    // Запрос без текста: маппер не затирает текст сообщения пустым значением.
    @Test
    void toMessageWithoutTextLeavesTextEmpty() {
        SendMessageRequest request = SendMessageRequest.builder().build();
        User sender = User.builder().id(1L).name("Sergey").build();
        Chat chat = Chat.builder().id(2L).build();

        Message message = messageMapper.toMessage(request, sender, chat);

        Assertions.assertNull(message.getText());
        Assertions.assertNotNull(message.getSentAt());
        Assertions.assertSame(sender, message.getSender());
        Assertions.assertSame(chat, message.getChat());
    }
}
