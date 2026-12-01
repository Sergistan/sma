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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.*;

// Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
// схему Liquibase — тесты не зависят от содержимого локальной БД.
// Идентификаторы не задаются вручную: IDENTITY присваивает их сразу при
// persist, поэтому связанные сущности видны друг другу без ухищрений с merge.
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

    @BeforeEach
    void setUp() {
        // Имена и почта уникальны: в БД уже есть сиды Liquibase (Sergey, Ilya...).
        user1 = User.builder()
                .name("SergeyRepo")
                .password(passwordEncoder.encode("111"))
                .email("sergey.repo@test.local")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .build();

        user2 = User.builder()
                .name("IlyaRepo")
                .password(passwordEncoder.encode("222"))
                .email("ilya.repo@test.local")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .messages(new ArrayList<>())
                .chats(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        chatWithLastMessage = Chat.builder()
                .createdAt(LocalDateTime.parse("2024-03-20T16:58:22.014357700"))
                .lastMessage("Text 2")
                .users(new HashSet<>())
                .messages(new ArrayList<>())
                .build();

        chatWithoutLastMessage = Chat.builder()
                .createdAt(LocalDateTime.parse("2024-03-20T16:58:22.014357700"))
                .lastMessage("")
                .users(new HashSet<>())
                .messages(null)
                .build();
    }

    // Последнее сообщение чата — самое свежее по id.
    @Test
    void getLastMessageFromChat() {
        chatWithLastMessage.setUsers(Set.of(user1, user2));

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

        chatWithLastMessage.setMessages(List.of(message1, message2));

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
        chatWithoutLastMessage.setUsers(Set.of(user1, user2));

        userRepository.save(user1);
        userRepository.save(user2);
        chatRepository.save(chatWithoutLastMessage);

        Assertions.assertNull(messageRepository.getLastMessageFromChat(chatWithoutLastMessage.getId()));
    }

    // История сообщений возвращается в порядке отправки.
    @Test
    void getAllMessagesInChat() {
        chatWithLastMessage.setUsers(Set.of(user1, user2));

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

        chatWithLastMessage.setMessages(List.of(message1, message2));

        userRepository.save(user1);
        userRepository.save(user2);
        chatRepository.save(chatWithLastMessage);
        Message messageSave1 = messageRepository.save(message1);
        Message messageSave2 = messageRepository.save(message2);

        List<Message> allMessagesInChat = messageRepository.getAllMessagesInChat(chatWithLastMessage.getId());

        Assertions.assertEquals(allMessagesInChat.get(0), messageSave1);
        Assertions.assertEquals(allMessagesInChat.get(1), messageSave2);
    }

    // Пустой чат — пустая история.
    @Test
    void getAllMessagesInChatWhenNotExistMessages() {
        chatWithoutLastMessage.setUsers(Set.of(user1, user2));

        userRepository.save(user1);
        userRepository.save(user2);
        chatRepository.save(chatWithoutLastMessage);

        Assertions.assertEquals(Collections.emptyList(), messageRepository.getAllMessagesInChat(chatWithoutLastMessage.getId()));
    }
}
