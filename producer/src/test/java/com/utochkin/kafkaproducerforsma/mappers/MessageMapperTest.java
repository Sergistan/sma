package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.dto.UpdateMessageDto;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

/**
 * Регрессионные тесты маппера сообщений: раньше sentAt при чтении и
 * обновлении перезаписывался текущим временем (LocalDateTime.now()).
 */
class MessageMapperTest {

    private final MessageMapper messageMapper = new MessageMapperImpl();

    // При чтении сообщения sentAt берётся из сущности, а не генерируется заново.
    @Test
    void toMessageDtoMapsSentAtFromEntity() {
        LocalDateTime sentAt = LocalDateTime.of(2024, 1, 12, 13, 56);
        Message message = Message.builder()
                .id(1L)
                .text("Text")
                .sentAt(sentAt)
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();

        MessageDto dto = messageMapper.toMessageDto(message);

        Assertions.assertEquals(sentAt, dto.getSentAt());
        Assertions.assertEquals("Sergey", dto.getSenderName());
        Assertions.assertEquals(1L, dto.getChatId());
    }

    // Редактирование текста не должно менять исходное время создания.
    @Test
    void updatePreservesOriginalSentAt() {
        LocalDateTime sentAt = LocalDateTime.of(2024, 1, 12, 13, 56);
        Message message = Message.builder()
                .id(1L)
                .text("Old text")
                .sentAt(sentAt)
                .sender(User.builder().id(1L).name("Sergey").build())
                .chat(Chat.builder().id(1L).build())
                .build();
        UpdateMessageDto updateMessageDto = new UpdateMessageDto(1L, 1L, "New text", "Sergey", false);

        Message updated = messageMapper.update(message, updateMessageDto);

        Assertions.assertEquals("New text", updated.getText());
        Assertions.assertEquals(sentAt, updated.getSentAt());
    }
}
