package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Юнит-тесты генерируемой MapStruct-реализации маппера чатов.
 *
 * Состав чата ограничен доменом: createChat создаёт чат на двоих, joinChat
 * возвращает в чат только того, кто его покинул, leaveChat помечает участие
 * статусом LEFT. Поэтому в тестах — один или два участника, как в жизни.
 *
 * Главный контракт — memberIds отдаются в детерминированном порядке (по id),
 * а не в случайном порядке обхода множества, и содержат только активных
 * участников: вышедший из чата в ответе не отображается.
 */
class ChatMapperTest {

    private final ChatMapper chatMapper = Mappers.getMapper(ChatMapper.class);

    // Участники в ответе отсортированы по id: состав хранится в Set, поэтому
    // порядок обхода не гарантирован, а клиенту нужен стабильный порядок
    // (LinkedHashSet с неотсортированным составом даёт [3, 7], а не [7, 3]).
    @Test
    void toResponseSortsMemberIdsById() {
        User first = User.builder().id(3L).name("Ilya").build();
        User second = User.builder().id(7L).name("Sergey").build();
        Chat chat = Chat.builder()
                .id(5L)
                .build();
        chat.setParticipants(new LinkedHashSet<>());
        chat.addParticipant(second);
        chat.addParticipant(first);

        ChatResponse response = chatMapper.toResponse(chat);

        Assertions.assertEquals(List.of(3L, 7L), response.getMemberIds());
    }

    // Ответ содержит все поля чата: id, дату создания, последнее сообщение
    // и отсортированные id участников — потеря любого поля ломает экран чата.
    @Test
    void toResponseMapsChatFields() {
        User first = User.builder().id(3L).name("Ilya").build();
        User second = User.builder().id(7L).name("Sergey").build();
        LocalDateTime createdAt = LocalDateTime.of(2024, 1, 12, 13, 56);
        Chat chat = Chat.builder()
                .id(5L)
                .createdAt(createdAt)
                .lastMessage("Последнее сообщение")
                .build();
        chat.addParticipant(first);
        chat.addParticipant(second);

        ChatResponse response = chatMapper.toResponse(chat);

        Assertions.assertEquals(5L, response.getId());
        Assertions.assertEquals(createdAt, response.getCreatedAt());
        Assertions.assertEquals("Последнее сообщение", response.getLastMessage());
        Assertions.assertEquals(List.of(3L, 7L), response.getMemberIds());
    }

    // Чат с одним участником — штатное состояние после leaveChat: вышедший
    // в ответ не попадает, в списке остаётся ровно один id.
    @Test
    void toResponseMapsSingleMember() {
        User onlyMember = User.builder().id(7L).name("Sergey").build();
        User departed = User.builder().id(8L).name("Ilya").build();
        Chat chat = Chat.builder().id(5L).build();
        chat.addParticipant(onlyMember);
        chat.addParticipant(departed, ParticipantStatus.LEFT);

        ChatResponse response = chatMapper.toResponse(chat);

        Assertions.assertEquals(List.of(7L), response.getMemberIds());
    }

    // Защитный сценарий: чат без участников в домене не сохраняется
    // (после ухода последнего чат удаляется), но маппер не должен на нём
    // падать — иначе любая неаккуратная правка кода уронит ответ чата.
    @Test
    void toResponseHandlesChatWithoutMembers() {
        Chat chat = Chat.builder().id(5L).build();

        ChatResponse response = chatMapper.toResponse(chat);

        Assertions.assertNotNull(response.getMemberIds());
        Assertions.assertTrue(response.getMemberIds().isEmpty());
    }

    // Список чатов маппится в список ответов по одному в один: количество и
    // порядок сохраняются, иначе лента чатов теряет записи.
    @Test
    void toListResponseMapsEveryChat() {
        Chat first = Chat.builder().id(1L).build();
        first.addParticipant(User.builder().id(10L).build());
        Chat second = Chat.builder().id(2L).build();
        second.addParticipant(User.builder().id(20L).build());

        List<ChatResponse> responses = chatMapper.toListResponse(List.of(first, second));

        Assertions.assertEquals(2, responses.size());
        Assertions.assertEquals(1L, responses.get(0).getId());
        Assertions.assertEquals(List.of(10L), responses.get(0).getMemberIds());
        Assertions.assertEquals(2L, responses.get(1).getId());
        Assertions.assertEquals(List.of(20L), responses.get(1).getMemberIds());
    }
}
