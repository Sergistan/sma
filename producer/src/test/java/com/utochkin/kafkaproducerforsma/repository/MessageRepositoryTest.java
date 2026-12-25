package com.utochkin.kafkaproducerforsma.repository;

import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Интеграционные тесты репозитория сообщений на настоящем postgres.
 *
 * Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
 * схему Liquibase — тесты не зависят от содержимого локальной БД.
 * Идентификаторы не задаются вручную: IDENTITY присваивает их сразу при
 * persist, поэтому связанные сущности видны друг другу без ухищрений с merge.
 *
 * Проверяются гарантии выборки: последнее сообщение чата — самое свежее по id,
 * история отдаётся постранично в порядке отправки, а native-запрос видит
 * pending-изменения (авто-флаш Hibernate).
 */
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class MessageRepositoryTest {
    @Autowired
    private MessageRepository messageRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ChatRepository chatRepository;
    PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private User user1;
    private User user2;
    private Chat chatWithLastMessage;
    private Chat chatWithoutLastMessage;

    // Подготовка данных: два друга-пользователя и два чата — с последним
    // сообщением и без него; сами сообщения создаются в каждом тесте.
    @BeforeEach
    void setUp() {
        // Имена и почта уникальны: в БД уже есть сиды Liquibase (Sergey, Ilya...).
        user1 = User.builder()
                .name("SergeyRepo")
                .password(passwordEncoder.encode("111"))
                .email("sergey.repo@test.local")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        user2 = User.builder()
                .name("IlyaRepo")
                .password(passwordEncoder.encode("222"))
                .email("ilya.repo@test.local")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        chatWithLastMessage = Chat.builder()
                .createdAt(LocalDateTime.parse("2024-03-20T16:58:22.014357700"))
                .lastMessage("Text 2")
                .participants(new HashSet<>())
                .build();

        chatWithoutLastMessage = Chat.builder()
                .createdAt(LocalDateTime.parse("2024-03-20T16:58:22.014357700"))
                .lastMessage("")
                .participants(new HashSet<>())
                .build();
    }

    // Последнее сообщение чата — самое свежее по id: в превью чата должно
    // показываться именно оно, а не случайное из истории.
    @Test
    void getLastMessageFromChat() {
        chatWithLastMessage.addParticipant(user1);
        chatWithLastMessage.addParticipant(user2);

        Message message1 = Message.builder()
                .text("Text 1")
                .sentAt(LocalDateTime.parse("2024-03-20T16:59:22.014357700"))
                .sender(user1)
                .chat(chatWithLastMessage)
                .build();

        Message message2 = Message.builder()
                .text("Text 2")
                .sentAt(LocalDateTime.parse("2024-03-20T17:00:22.014357700"))
                .sender(user2)
                .chat(chatWithLastMessage)
                .build();


        userRepository.save(user1);
        userRepository.save(user2);
        chatRepository.save(chatWithLastMessage);
        messageRepository.save(message1);
        messageRepository.save(message2);

        Assertions.assertEquals(message2.getText(), messageRepository.getLastMessageFromChat(chatWithLastMessage.getId()));
    }

    // Чат без сообщений — метод возвращает null.
    @Test
    void getLastMessageFromChatWhenNotLastMessage() {
        chatWithoutLastMessage.addParticipant(user1);
        chatWithoutLastMessage.addParticipant(user2);

        userRepository.save(user1);
        userRepository.save(user2);
        chatRepository.save(chatWithoutLastMessage);

        Assertions.assertNull(messageRepository.getLastMessageFromChat(chatWithoutLastMessage.getId()));
    }

    // История сообщений постранично, в порядке отправки (по id): постраничная
    // выдача не должна переставлять сообщения.
    @Test
    void getMessagesInChat() {
        chatWithLastMessage.addParticipant(user1);
        chatWithLastMessage.addParticipant(user2);

        Message message1 = Message.builder()
                .text("Text 1")
                .sentAt(LocalDateTime.parse("2024-03-20T16:59:22.014357700"))
                .sender(user1)
                .chat(chatWithLastMessage)
                .build();

        Message message2 = Message.builder()
                .text("Text 2")
                .sentAt(LocalDateTime.parse("2024-03-20T17:00:22.014357700"))
                .sender(user2)
                .chat(chatWithLastMessage)
                .build();


        userRepository.save(user1);
        userRepository.save(user2);
        chatRepository.save(chatWithLastMessage);
        Message messageSave1 = messageRepository.save(message1);
        Message messageSave2 = messageRepository.save(message2);

        Page<Message> firstPage = messageRepository.getMessagesInChat(chatWithLastMessage.getId(), PageRequest.of(0, 1));
        Assertions.assertEquals(List.of(messageSave1), firstPage.getContent());
        Assertions.assertEquals(2, firstPage.getTotalElements());

        Page<Message> secondPage = messageRepository.getMessagesInChat(chatWithLastMessage.getId(), PageRequest.of(1, 1));
        Assertions.assertEquals(List.of(messageSave2), secondPage.getContent());
    }

    // Пустой чат — пустая страница истории.
    @Test
    void getMessagesInChatWhenNotExistMessages() {
        chatWithoutLastMessage.addParticipant(user1);
        chatWithoutLastMessage.addParticipant(user2);

        userRepository.save(user1);
        userRepository.save(user2);
        chatRepository.save(chatWithoutLastMessage);

        Page<Message> page = messageRepository.getMessagesInChat(chatWithoutLastMessage.getId(), PageRequest.of(0, 10));
        Assertions.assertEquals(Collections.emptyList(), page.getContent());
        Assertions.assertEquals(0, page.getTotalElements());
    }

    // Регрессионная проверка авто-флаша: MessageServiceImpl.refreshLastMessageAtChat
    // читает последнее сообщение native-запросом сразу после pending
    // UPDATE/DELETE (до коммита) — без авто-флаша кэш chats.last_message протухает.
    @Test
    void nativeLastMessageSeesPendingChanges() {
        chatWithLastMessage.addParticipant(user1);
        chatWithLastMessage.addParticipant(user2);

        Message message1 = Message.builder()
                .text("Text 1")
                .sentAt(LocalDateTime.parse("2024-03-20T16:59:22.014357700"))
                .sender(user1)
                .chat(chatWithLastMessage)
                .build();

        Message message2 = Message.builder()
                .text("Text 2")
                .sentAt(LocalDateTime.parse("2024-03-20T17:00:22.014357700"))
                .sender(user2)
                .chat(chatWithLastMessage)
                .build();

        userRepository.save(user1);
        userRepository.save(user2);
        chatRepository.save(chatWithLastMessage);
        messageRepository.save(message1);
        messageRepository.save(message2);

        // Pending UPDATE: managed-сущность изменена, UPDATE уйдёт в БД только при flush.
        message2.setText("Text 2 EDITED");
        Assertions.assertEquals("Text 2 EDITED", messageRepository.getLastMessageFromChat(chatWithLastMessage.getId()),
                "Авто-флаша нет: native-запрос не видит pending UPDATE");

        // Pending DELETE: em.remove выполнится в БД только при flush.
        messageRepository.delete(message2);
        Assertions.assertEquals("Text 1", messageRepository.getLastMessageFromChat(chatWithLastMessage.getId()),
                "Авто-флаша нет: native-запрос не видит pending DELETE");
    }
}
