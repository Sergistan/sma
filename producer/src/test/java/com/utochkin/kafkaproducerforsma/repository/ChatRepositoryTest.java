package com.utochkin.kafkaproducerforsma.repository;

import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Интеграционные тесты репозитория чатов на настоящем postgres.
 *
 * Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
 * схему Liquibase — тесты не зависят от содержимого локальной БД.
 * Имена уникальны: в БД уже есть сиды Liquibase (Sergey, Ilya...).
 *
 * Проверяются главные гарантии: участие в чате определяется по строке
 * users_chats (в том числе после выхода — строка остаётся), а чат пары
 * находится и не создаётся повторно.
 */
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ChatRepositoryTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ChatRepository chatRepository;
    @Autowired
    private EntityManager entityManager;

    private Long chatId;
    private Long user1Id;
    private Long user2Id;
    private final String member1 = "SergeyChatRepo";
    private final String member2 = "IlyaChatRepo";
    private final String outsider = "AlinaChatRepo";

    // Подготовка данных: три пользователя (двое участников чата и посторонний)
    // и общий чат двоих, который сохраняется для всех тестов класса.
    @BeforeEach
    void setUp() {
        User user1 = User.builder()
                .name(member1)
                .password("111")
                .email("sergey.chat.repo@test.local")
                .role(Role.ROLE_USER)
                .build();
        User user2 = User.builder()
                .name(member2)
                .password("222")
                .email("ilya.chat.repo@test.local")
                .role(Role.ROLE_USER)
                .build();
        User user3 = User.builder()
                .name(outsider)
                .password("333")
                .email("alina.chat.repo@test.local")
                .role(Role.ROLE_USER)
                .build();
        userRepository.save(user1);
        userRepository.save(user2);
        userRepository.save(user3);
        user1Id = user1.getId();
        user2Id = user2.getId();

        // Чат двоих: Chat — владелец связи, строки участия users_chats
        // пишутся при сохранении самого чата.
        Chat chat = Chat.builder()
                .createdAt(LocalDateTime.now())
                .build();
        chat.addParticipant(user1);
        chat.addParticipant(user2);
        chatId = chatRepository.save(chat).getId();
    }

    // Участники чата опознаются одним SQL-запросом: проверка доступа к
    // переписке не должна грузить чат целиком.
    @Test
    void isParticipantTrueForParticipants() {
        Assertions.assertTrue(chatRepository.isParticipant(chatId, member1, ParticipantStatus.ACTIVE));
        Assertions.assertTrue(chatRepository.isParticipant(chatId, member2, ParticipantStatus.ACTIVE));
    }

    // Посторонний участником не является — доступ к чужой переписке закрыт.
    @Test
    void isParticipantFalseForOutsider() {
        Assertions.assertFalse(chatRepository.isParticipant(chatId, outsider, ParticipantStatus.ACTIVE));
    }

    // Несуществующий чат не «состоит» ни из кого — без утечки факта
    // существования чата.
    @Test
    void isParticipantFalseForMissingChat() {
        Assertions.assertFalse(chatRepository.isParticipant(-1L, member1, ParticipantStatus.ACTIVE));
    }

    // Вышедший из чата активным участником не является: доступ к переписке
    // у него нет, но его строка участия остаётся — по ней находится чат пары.
    @Test
    void isParticipantFalseForLeftParticipant() {
        leaveChat(member1);
        entityManager.flush();

        Assertions.assertFalse(chatRepository.isParticipant(chatId, member1, ParticipantStatus.ACTIVE));
        Assertions.assertTrue(chatRepository.isParticipant(chatId, member1, ParticipantStatus.LEFT));
    }

    // Чат пары находится и после выхода одного из участников: строка участия
    // не удаляется, поэтому повторное создание чата для той же пары не создаст
    // второй чат.
    @Test
    void findCommonChatFindsChatAfterLeave() {
        leaveChat(member1);
        entityManager.flush();

        Optional<Chat> found = chatRepository.findCommonChat(user1Id, user2Id);

        Assertions.assertTrue(found.isPresent());
        Assertions.assertEquals(chatId, found.get().getId());
    }

    // Чат пары находится и когда участники в чате (обычное состояние).
    @Test
    void findCommonChatFindsChatOfPair() {
        Optional<Chat> found = chatRepository.findCommonChat(user1Id, user2Id);

        Assertions.assertTrue(found.isPresent());
        Assertions.assertEquals(chatId, found.get().getId());
    }

    // Чат другой пары — не наш: у чата нет посторонних участников.
    @Test
    void findCommonChatEmptyForOtherPair() {
        User user3 = userRepository.findByName(outsider).orElseThrow();

        Assertions.assertTrue(chatRepository.findCommonChat(user1Id, user3.getId()).isEmpty());
    }

    // Чаты пользователя: и активные, и те, из которых он вышел (строка
    // участия остаётся, поэтому чат находится всегда).
    @Test
    void findChatsOfUserReturnsChatsIncludingLeftOnes() {
        leaveChat(member1);
        entityManager.flush();

        Page<Chat> page = chatRepository.findChatsOfUser(user1Id, PageRequest.of(0, 10));

        Assertions.assertEquals(1, page.getTotalElements());
        Assertions.assertEquals(chatId, page.getContent().get(0).getId());
        // Чат, из которого вышели, виден в списке своих чатов — иначе вернуться
        // в него невозможно (id чата негде взять).
        Assertions.assertEquals(ParticipantStatus.LEFT, page.getContent().get(0).statusOf(user1Id));
    }

    // Помечает участие пользователя как «вышел из чата» (строка остаётся).
    private void leaveChat(String username) {
        Chat chat = chatRepository.findById(chatId).orElseThrow();
        chat.getParticipants().stream()
                .filter(participant -> participant.getUser().getName().equals(username))
                .forEach(participant -> participant.setStatus(ParticipantStatus.LEFT));
    }
}
