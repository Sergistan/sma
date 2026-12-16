package com.utochkin.kafkaproducerforsma.mappers;

import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.LocalDateTime;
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

    // Пары id участников. У User нет equals/hashCode, поэтому элементы HashSet
    // попадают в корзины по identity-hashCode, а он меняется от запуска к
    // запуску: порядок обхода одного и того же чата между прогонами разный.
    // Поэтому проверка сортировки идёт сразу по нескольким парам — если
    // маппер перестанет сортировать, тест поймает это практически всегда.
    private static final List<List<Long>> PARTICIPANT_PAIRS = List.of(
            List.of(3L, 7L),
            List.of(10L, 20L),
            List.of(100L, 2L),
            List.of(55L, 8L),
            List.of(9L, 64L),
            List.of(1L, 33L),
            List.of(77L, 5L),
            List.of(12L, 90L),
            List.of(41L, 26L),
            List.of(18L, 6L)
    );

    // Идентификаторы участников в ответе отсортированы по id: состав
    // участников хранится в Set, поэтому порядок обхода не гарантирован, а
    // клиенту нужен стабильный порядок (иначе diff/сравнение ломается).
    @Test
    void toResponseSortsMemberIdsById() {
        for (List<Long> pair : PARTICIPANT_PAIRS) {
            User first = User.builder().id(pair.get(0)).name("User" + pair.get(0)).build();
            User second = User.builder().id(pair.get(1)).name("User" + pair.get(1)).build();
            Chat chat = Chat.builder()
                    .id(5L)
                    .build();
            chat.addParticipant(first);
            chat.addParticipant(second);

            ChatResponse response = chatMapper.toResponse(chat);

            Assertions.assertEquals(pair.stream().sorted().toList(), response.getMemberIds(),
                    "memberIds должны быть отсортированы по id для пары " + pair);
        }
    }

    // Ответ содержит все поля чата: id, дату создания, последнее сообщение
    // и отсортированные id участников.
    @Test
    void toResponseMapsChatFields() {
        User first = User.builder().id(3L).name("Ilya").build();
        User second = User.builder().id(7L).name("Sergey").build();
        LocalDateTime createdAt = LocalDateTime.of(2024, 1, 12, 13, 56);
        Chat chat = Chat.builder()
                .id(5L)
                .createdAt(createdAt)
                .lastMessage("Last message")
                .build();
        chat.addParticipant(first);
        chat.addParticipant(second);

        ChatResponse response = chatMapper.toResponse(chat);

        Assertions.assertEquals(5L, response.getId());
        Assertions.assertEquals(createdAt, response.getCreatedAt());
        Assertions.assertEquals("Last message", response.getLastMessage());
        Assertions.assertEquals(List.of(3L, 7L), response.getMemberIds());
    }

    // Чат с одним участником — штатная ситуация: остался только один, второй
    // вышел (leaveChat). В ответе — список из одного id.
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

    // Список чатов маппится в список ответов по одному в один.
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
