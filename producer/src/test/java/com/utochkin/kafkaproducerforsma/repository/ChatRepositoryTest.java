package com.utochkin.kafkaproducerforsma.repository;

import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.Set;

// Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
// схему Liquibase — тесты не зависят от содержимого локальной БД.
// Имена уникальны: в БД уже есть сиды Liquibase (Sergey, Ilya...).
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ChatRepositoryTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ChatRepository chatRepository;

    private Long chatId;
    private final String member1 = "SergeyChatRepo";
    private final String member2 = "IlyaChatRepo";
    private final String outsider = "AlinaChatRepo";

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

        // Чат двоих: Chat — владелец связи, JOIN-строки users_chats
        // пишутся при сохранении самого чата.
        Chat chat = Chat.builder()
                .createdAt(LocalDateTime.now())
                .users(Set.of(user1, user2))
                .build();
        chatId = chatRepository.save(chat).getId();
    }

    // Участники чата опознаются одним SQL-запросом.
    @Test
    void isChatMemberTrueForParticipants() {
        Assertions.assertTrue(chatRepository.isChatMember(chatId, member1));
        Assertions.assertTrue(chatRepository.isChatMember(chatId, member2));
    }

    // Посторонний участником не является.
    @Test
    void isChatMemberFalseForOutsider() {
        Assertions.assertFalse(chatRepository.isChatMember(chatId, outsider));
    }

    // Несуществующий чат не «состоит» ни из кого — без утечки факта
    // существования чата.
    @Test
    void isChatMemberFalseForMissingChat() {
        Assertions.assertFalse(chatRepository.isChatMember(-1L, member1));
    }
}
