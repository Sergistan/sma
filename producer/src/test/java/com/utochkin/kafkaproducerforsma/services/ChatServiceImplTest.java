package com.utochkin.kafkaproducerforsma.services;

import com.utochkin.kafkaproducerforsma.dto.request.CreateChatRequest;
import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ChatNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.ChatMapper;
import com.utochkin.kafkaproducerforsma.mappers.MessageMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ChatParticipant;
import com.utochkin.kafkaproducerforsma.models.ChatParticipantId;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.MessageRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.AdminAccessChecker;
import com.utochkin.kafkaproducerforsma.security.CurrentUserProvider;
import com.utochkin.kafkaproducerforsma.services.impl.ChatServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.*;

import static org.mockito.Mockito.*;

/**
 * Правила чатов: чат между двумя друзьями, не более одного чата на пару.
 *
 * Главное правило, которое проверяет этот тест: выход из чата не удаляет
 * связь, а помечает её статусом LEFT. Поэтому чат пары находится всегда
 * (findCommonChat), а вернуться в него может только тот, кто его покинул.
 */
@ExtendWith(MockitoExtension.class)
class ChatServiceImplTest {

    @InjectMocks
    private ChatServiceImpl chatService;
    @Mock
    private ChatRepository chatRepository;
    @Mock
    private MessageRepository messageRepository;
    @Mock
    private ChatMapper chatMapper;
    @Mock
    private MessageMapper messageMapper;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AdminAccessChecker adminAccessChecker;
    @Mock
    private CurrentUserProvider currentUserProvider;
    @Mock
    private SecurityContext securityContext;
    @Mock
    private Authentication authentication;
    PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    // SecurityContextHolder — thread-local: контекст, оставленный после теста,
    // «протекает» в тесты, идущие позже в том же потоке. Чистим после каждого теста.
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // Участник чата читает его данные: доступ проверяется по составу
    // участников, поэтому посторонний в чат не попадёт.
    @Test
    void getChatById() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1);
        chat.addParticipant(user2);

        ChatResponse chatResponse = new ChatResponse(1L, null, "Msg", List.of(user1.getId(), user2.getId()));

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(chatRepository.findById(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertEquals(ParticipantStatus.ACTIVE, participantOf(chat, user1).getStatus());

        when(chatMapper.toResponse(chat)).thenReturn(chatResponse);

        Assertions.assertEquals(chatResponse, chatService.getChatById(chat.getId()));
    }

    // Чужой чат -> ForbiddenException: не-участник не должен видеть переписку.
    @Test
    void getChatByIdAccessDenied() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .lastMessage("Msg")
                .build();

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(chatRepository.findById(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.getChatById(chat.getId()));
    }

    // Вышедший из чата доступа к переписке не получает: его участие помечено
    // LEFT, а активным участником он уже не является.
    @Test
    void getChatByIdAccessDeniedForLeftParticipant() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .role(Role.ROLE_USER)
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1, ParticipantStatus.LEFT);
        chat.addParticipant(user2);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(chatRepository.findById(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.getChatById(chat.getId()));
    }

    // Чат между друзьями создаётся: доступ есть у обоих участников, а пара
    // получает ровно один общий чат.
    @Test
    void createChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        CreateChatRequest request = new CreateChatRequest(user1.getId(), user2.getId());

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        // Метод createChat блокирует строки участников в порядке возрастания id.
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertEquals(user1.getFriends(), Set.of(user2));

        ChatResponse chatResponse = new ChatResponse(1L, LocalDateTime.now(), "Msg", List.of(user1.getId(), user2.getId()));

        when(chatMapper.toResponse(any(Chat.class))).thenReturn(chatResponse);

        Assertions.assertEquals(chatResponse, chatService.createChat(request));
    }

    // Чат создаёт и второй участник пары (у него больший id): проверка доступа
    // сравнивает имя с обоими участниками, а не только с первым.
    @Test
    void createChatBySecondParticipant() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        user1.addFriend(user2);
        user2.addFriend(user1);

        CreateChatRequest chatDto = new CreateChatRequest(user1.getId(), user2.getId());

        // Текущий пользователь — второй участник (его id больше).
        doReturn(user2.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        ChatResponse chatResponse = new ChatResponse(1L, LocalDateTime.now(), "Msg", List.of(user1.getId(), user2.getId()));
        when(chatMapper.toResponse(any(Chat.class))).thenReturn(chatResponse);

        Assertions.assertEquals(chatResponse, chatService.createChat(chatDto));
    }

    // Создание чата без участия текущего пользователя -> ForbiddenException:
    // инициировать чат может только один из его участников.
    @Test
    void createChatAccessDenied() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .build();

        CreateChatRequest chatDto = new CreateChatRequest(user1.getId(), user2.getId());

        user1.addFriend(user2);
        user2.addFriend(user1);

        doReturn(user3.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.createChat(chatDto));
    }

    // Не-друзья не могут создать чат -> BadInputDataException: чат заводится
    // только между теми, кто дружит.
    @Test
    void createChatDontFriend() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        CreateChatRequest chatDto = new CreateChatRequest(user1.getId(), user2.getId());

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> chatService.createChat(chatDto));
    }

    // Чат «с самим собой» -> BadInputDataException ещё до обращений к БД.
    @Test
    void createChatYourself() {
        CreateChatRequest chatDto = new CreateChatRequest(1L, 1L);
        Assertions.assertThrows(BadInputDataException.class, () -> chatService.createChat(chatDto));
    }

    // Повторное создание чата активным участником -> BadInputDataException:
    // у пары не может быть двух чатов.
    @Test
    void createChatAlreadyHaveChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1);
        chat.addParticipant(user2);

        user1.addFriend(user2);
        user2.addFriend(user1);
        // Общий чат существует — репозиторий находит его одним запросом.
        when(chatRepository.findCommonChat(user1.getId(), user2.getId())).thenReturn(Optional.of(chat));

        CreateChatRequest chatDto = new CreateChatRequest(user1.getId(), user2.getId());

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(BadInputDataException.class, () -> chatService.createChat(chatDto));
    }

    // Чат пары уже есть, а текущий пользователь из него вышел: второй чат
    // не создаётся — пользователь возвращается в существующий (тот же
    // chatId, та же история сообщений).
    @Test
    void createChatReturnsLeftUserToExistingChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1, ParticipantStatus.LEFT);
        chat.addParticipant(user2);

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(chatRepository.findCommonChat(user1.getId(), user2.getId())).thenReturn(Optional.of(chat));

        CreateChatRequest chatDto = new CreateChatRequest(user1.getId(), user2.getId());

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        ChatResponse chatResponse = new ChatResponse(1L, null, "Msg", List.of(user1.getId(), user2.getId()));
        when(chatMapper.toResponse(chat)).thenReturn(chatResponse);

        Assertions.assertEquals(chatResponse, chatService.createChat(chatDto));
        // Участие восстановлено, а второй чат не создавался.
        Assertions.assertEquals(ParticipantStatus.ACTIVE, participantOf(chat, user1).getStatus());
        Assertions.assertNull(participantOf(chat, user1).getLeftAt());
        verify(chatRepository, never()).save(any(Chat.class));
    }

    // Удаление чата участником: чат исчезает вместе со своей перепиской.
    @Test
    void deleteChatById() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1);
        chat.addParticipant(user2);

        user1.addFriend(user2);
        user2.addFriend(user1);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(chatRepository.findById(chat.getId())).thenReturn(Optional.of(chat));

        chatService.deleteChatById(chat.getId());

        verify(chatRepository, times(1)).deleteById(chat.getId());
    }

    // Удаление чужого чата -> ForbiddenException: посторонний не может удалить
    // чужую переписку.
    @Test
    void deleteChatByIdAccessDenied() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user2);

        user1.addFriend(user2);
        user2.addFriend(user1);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(chatRepository.findById(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.deleteChatById(chat.getId()));
    }

    // Удалить чат может и вышедший из него участник: разрыв дружбы приходит
    // как раз от того, кто мог уже покинуть чат.
    @Test
    void deleteChatByIdAllowedForLeftParticipant() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .role(Role.ROLE_USER)
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1, ParticipantStatus.LEFT);
        chat.addParticipant(user2);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);

        when(chatRepository.findById(chat.getId())).thenReturn(Optional.of(chat));

        chatService.deleteChatById(chat.getId());

        verify(chatRepository, times(1)).deleteById(chat.getId());
    }

    // Возврат в чат: вышедший участник восстанавливает своё участие, иначе
    // вернуться после выхода было бы невозможно.
    @Test
    void joinChatReturnsLeftParticipant() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1, ParticipantStatus.LEFT);
        chat.addParticipant(user2);

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertTrue(user2.getFriends().contains(user1));

        Assertions.assertEquals(user1.getId(), chatService.joinChat(chat.getId()));
        Assertions.assertEquals(ParticipantStatus.ACTIVE, participantOf(chat, user1).getStatus());
        Assertions.assertNull(participantOf(chat, user1).getLeftAt());
    }

    // Активный участник не вступает повторно -> BadInputDataException:
    // повторное вступление не должно плодить строки участия.
    @Test
    void joinChatAlreadyMember() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user2);

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(currentUserProvider.currentUser()).thenReturn(user2);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertThrows(BadInputDataException.class, () -> chatService.joinChat(chat.getId()));
    }

    // Посторонний в чат не вступает: вернуться может только тот, кто этот
    // чат покинул, — иначе у пары появился бы второй чат.
    @Test
    void joinChatForeignUserForbidden() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .password(passwordEncoder.encode("333"))
                .email("umamimi@ya.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user2);

        user3.addFriend(user2);
        user2.addFriend(user3);

        when(currentUserProvider.currentUser()).thenReturn(user3);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.joinChat(chat.getId()));
    }

    // Разрыв дружбы до возвращения -> ForbiddenException: в чат возвращаются
    // только друзья.
    @Test
    void joinChatUserCantJoinInThisChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1, ParticipantStatus.LEFT);
        chat.addParticipant(user2);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.joinChat(chat.getId()));
    }

    // Возврат в чат, где активных участников не осталось (все вышли) —
    // BadInputDataException: возвращаться некому, чат остаётся пустым.
    @Test
    void joinChatWhenNoOtherActiveParticipants() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        // Пользователь вышел и хочет вернуться, но активных участников нет.
        chat.addParticipant(user1, ParticipantStatus.LEFT);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertThrows(BadInputDataException.class, () -> chatService.joinChat(chat.getId()));
        // Участие не восстановлено.
        Assertions.assertEquals(ParticipantStatus.LEFT, participantOf(chat, user1).getStatus());
    }

    // Защитный фильтр otherActiveMember: собственная активная строка участия
    // пользователя не должна выдаваться за «другого участника» — состояние
    // собрано вручную, чтобы проверить фильтр.
    @Test
    void joinChatExcludesCurrentUserFromOtherActiveMembers() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        user2.addFriend(user1);

        Set<ChatParticipant> participants = new LinkedHashSet<>();
        // Первая строка пользователя — со статусом LEFT (её находит participantOf).
        participants.add(ChatParticipant.builder()
                .id(new ChatParticipantId(1L, user1.getId()))
                .user(user1)
                .status(ParticipantStatus.LEFT)
                .build());
        // Вторая строка того же пользователя — ACTIVE: её фильтр обязан отсечь.
        participants.add(ChatParticipant.builder()
                .id(new ChatParticipantId(1L, user1.getId()))
                .user(user1)
                .status(ParticipantStatus.ACTIVE)
                .build());
        participants.add(ChatParticipant.builder()
                .id(new ChatParticipantId(1L, user2.getId()))
                .user(user2)
                .status(ParticipantStatus.ACTIVE)
                .build());

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .participants(participants)
                .build();

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));
        // Блокируется только «другой участник» — собственная строка
        // пользователя отсечена фильтром и не блокируется.
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        // Возврат удался: «другим участником» оказался именно user2, а не сам user1.
        Assertions.assertEquals(user1.getId(), chatService.joinChat(chat.getId()));
    }

    // Проверка участия для WebSocket-подписки: активный участник получает
    // доступ к каналу чата.
    @Test
    void isChatMemberReturnsTrueForActiveParticipant() {
        when(chatRepository.isParticipant(1L, "Sergey", ParticipantStatus.ACTIVE)).thenReturn(true);

        Assertions.assertTrue(chatService.isChatMember(1L, "Sergey"));
    }

    // Проверка участия для WebSocket-подписки: вышедший (LEFT) и посторонний
    // участниками чата не считаются — подписка им запрещена.
    @Test
    void isChatMemberReturnsFalseForLeftParticipant() {
        when(chatRepository.isParticipant(1L, "Sergey", ParticipantStatus.ACTIVE)).thenReturn(false);

        Assertions.assertFalse(chatService.isChatMember(1L, "Sergey"));
    }

    // Выход из чата: строка участия остаётся, ей ставится статус LEFT — связь
    // не удаляется, чтобы к чату можно было вернуться.
    @Test
    void leaveChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1);
        chat.addParticipant(user2);

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertEquals(ParticipantStatus.ACTIVE, participantOf(chat, user1).getStatus());

        Assertions.assertEquals(user1.getId(), chatService.leaveChat(chat.getId()));
        // Связь не удалена — статус участника LEFT.
        Assertions.assertEquals(ParticipantStatus.LEFT, participantOf(chat, user1).getStatus());
        Assertions.assertNotNull(participantOf(chat, user1).getLeftAt());
        // Второй участник в чате остался — чат жив.
        verify(chatRepository, never()).deleteById(chat.getId());
    }

    // Выход из чужого чата -> ForbiddenException: посторонний не может
    // изменить чужое участие.
    @Test
    void leaveChatAccessDenied() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1);

        when(currentUserProvider.currentUser()).thenReturn(user2);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.leaveChat(chat.getId()));
    }

    // Повторный выход из чата -> BadInputDataException: участник уже помечен
    // как LEFT, повторный выход не меняет ничего.
    @Test
    void leaveChatTwice() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .role(Role.ROLE_USER)
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1, ParticipantStatus.LEFT);
        chat.addParticipant(user2);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertThrows(BadInputDataException.class, () -> chatService.leaveChat(chat.getId()));
    }

    // Активных участников не осталось — чат удаляется: пара освобождается
    // для нового чата.
    @Test
    void leaveChatWhenChatIsEmpty() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .password(passwordEncoder.encode("222"))
                .email("dzaga73i98@gmail.com")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1, ParticipantStatus.LEFT);
        chat.addParticipant(user2);

        user1.addFriend(user2);
        user2.addFriend(user1);

        when(currentUserProvider.currentUser()).thenReturn(user2);
        when(chatRepository.findChatByIdForUpdate(chat.getId())).thenReturn(Optional.of(chat));

        Assertions.assertEquals(user2.getId(), chatService.leaveChat(chat.getId()));
        verify(chatRepository, times(1)).deleteById(chat.getId());
    }

    // Последнее сообщение чата: участник читает превью переписки, а посторонний
    // — нет.
    @Test
    void getLastMessage() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(Collections.emptySet())
                .followers(Collections.emptySet())
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);
        when(chatRepository.isParticipant(chat.getId(), user1.getName(), ParticipantStatus.ACTIVE)).thenReturn(true);

        when(messageRepository.getLastMessageFromChat(chat.getId())).thenReturn(chat.getLastMessage());

        Assertions.assertEquals(chat.getLastMessage(), chatService.getLastMessage(chat.getId()));
    }

    // Чужой чат -> ForbiddenException: превью чужой переписки не отдаётся.
    @Test
    void getLastMessageAccessDenied() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user2);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);
        when(chatRepository.isParticipant(chat.getId(), user1.getName(), ParticipantStatus.ACTIVE)).thenReturn(false);
        when(chatRepository.existsById(chat.getId())).thenReturn(true);

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.getLastMessage(chat.getId()));
    }

    // Чата нет вовсе -> 404 (не 403): отсутствие чата и чужой чат — разные
    // ответы клиенту.
    @Test
    void getLastMessageChatNotFound() {
        doReturn("Sergey").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);
        when(chatRepository.isParticipant(1L, "Sergey", ParticipantStatus.ACTIVE)).thenReturn(false);
        when(chatRepository.existsById(1L)).thenReturn(false);

        Assertions.assertThrows(ChatNotFoundException.class, () -> chatService.getLastMessage(1L));
    }

    // История сообщений чата: участник получает постраничную историю
    // переписки в DTO.
    @Test
    void getAllMessagesInChat() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Message msg1 = new Message(1L, "1 MSG", LocalDateTime.now(), user1, null);
        Message msg2 = new Message(2L, "2 MSG", LocalDateTime.now(), user1, null);

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user1);

        msg1.setChat(chat);
        msg2.setChat(chat);

        MessageResponse msg1Dto = new MessageResponse(1L, 1L, "1 MSG", msg1.getSender().getName(), msg1.getSentAt());
        MessageResponse msg2Dto = new MessageResponse(2L, 1L, "2 MSG", msg2.getSender().getName(), msg2.getSentAt());

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);
        when(chatRepository.isParticipant(chat.getId(), user1.getName(), ParticipantStatus.ACTIVE)).thenReturn(true);

        List<Message> history = List.of(msg1, msg2);

        when(messageRepository.getMessagesInChat(chat.getId(), PageRequest.of(0, 10))).thenReturn(new PageImpl<>(history));

        when(messageMapper.toListResponse(history)).thenReturn(List.of(msg1Dto, msg2Dto));

        Assertions.assertEquals(List.of(msg1Dto, msg2Dto), chatService.getAllMessagesInChat(chat.getId(), PageRequest.of(0, 10)));
    }

    // Чужая история -> ForbiddenException: переписка чужого чата не отдаётся.
    @Test
    void getAllMessagesInChatAccessDenied() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .build();

        Chat chat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg")
                .build();
        chat.addParticipant(user2);

        doReturn(user1.getName()).when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);
        when(chatRepository.isParticipant(chat.getId(), user1.getName(), ParticipantStatus.ACTIVE)).thenReturn(false);
        when(chatRepository.existsById(chat.getId())).thenReturn(true);

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.getAllMessagesInChat(chat.getId(), PageRequest.of(0, 10)));
    }

    // Все чаты (только ADMIN): посторонний список переписок не должен утекать.
    @Test
    void getAllChats() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        User user3 = User.builder()
                .id(3L)
                .name("Alina")
                .role(Role.ROLE_USER)
                .friends(new HashSet<>())
                .build();

        Chat chat1 = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg1")
                .build();
        chat1.addParticipant(user1);
        chat1.addParticipant(user2);

        Chat chat2 = Chat.builder()
                .id(2L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg2")
                .build();
        chat2.addParticipant(user1);
        chat2.addParticipant(user3);

        user1.addFriend(user2);
        user2.addFriend(user1);
        user1.addFriend(user3);
        user3.addFriend(user1);

        ChatResponse chatDto1 = new ChatResponse(1L, chat1.getCreatedAt(), "Msg1", List.of(user1.getId(), user2.getId()));
        ChatResponse chatDto2 = new ChatResponse(1L, chat2.getCreatedAt(), "Msg2", List.of(user1.getId(), user3.getId()));

        // Мок проверки прав по умолчанию пропускает администратора.
        when(chatRepository.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(List.of(chat1, chat2)));

        when(chatMapper.toListResponse(List.of(chat1, chat2))).thenReturn(List.of(chatDto1, chatDto2));

        Assertions.assertEquals(List.of(chatDto1, chatDto2), chatService.getAllChats(PageRequest.of(0, 10)));
    }

    // Чаты текущего пользователя: и активные, и те, из которых он вышел.
    // У каждого — свой статус участия: вышедший знает, что чат можно открыть
    // заново (POST /chats/{chatId}/members).
    @Test
    void getMyChats() {
        User user1 = User.builder()
                .id(1L)
                .name("Sergey")
                .role(Role.ROLE_USER)
                .build();

        User user2 = User.builder()
                .id(2L)
                .name("Ilya")
                .role(Role.ROLE_USER)
                .build();

        Chat activeChat = Chat.builder()
                .id(1L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg1")
                .build();
        activeChat.addParticipant(user1);
        activeChat.addParticipant(user2);

        Chat leftChat = Chat.builder()
                .id(2L)
                .createdAt(LocalDateTime.now())
                .lastMessage("Msg2")
                .build();
        leftChat.addParticipant(user1, ParticipantStatus.LEFT);
        leftChat.addParticipant(user2);

        when(currentUserProvider.currentUser()).thenReturn(user1);
        when(chatRepository.findChatsOfUser(user1.getId(), PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(List.of(activeChat, leftChat)));

        when(chatMapper.toMyResponse(activeChat, ParticipantStatus.ACTIVE))
                .thenReturn(MyChatResponse.builder()
                        .id(1L)
                        .memberIds(List.of(user1.getId(), user2.getId()))
                        .status(ParticipantStatus.ACTIVE)
                        .build());
        when(chatMapper.toMyResponse(leftChat, ParticipantStatus.LEFT))
                .thenReturn(MyChatResponse.builder()
                        .id(2L)
                        .memberIds(List.of(user2.getId()))
                        .status(ParticipantStatus.LEFT)
                        .build());

        List<MyChatResponse> chats = chatService.getMyChats(PageRequest.of(0, 10));

        Assertions.assertEquals(2, chats.size());
        Assertions.assertEquals(ParticipantStatus.ACTIVE, chats.get(0).getStatus());
        Assertions.assertEquals(ParticipantStatus.LEFT, chats.get(1).getStatus());
        // Вышедшего в составе чата нет — он не участник переписки.
        Assertions.assertEquals(List.of(user2.getId()), chats.get(1).getMemberIds());
    }

    // Не-администратор -> ForbiddenException: список всех чатов наружу
    // не отдаётся.
    @Test
    void getAllChatsAccessDenied() {
        // Проверка прав отклоняет не-администратора.
        doThrow(ForbiddenException.class).when(adminAccessChecker).checkAdminAccess();

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.getAllChats(PageRequest.of(0, 10)));
    }

    // Строка участия пользователя в чате: по ней проверяются статус (ACTIVE/LEFT)
    // и время выхода из чата.
    private static ChatParticipant participantOf(Chat chat, User user) {
        return chat.getParticipants().stream()
                .filter(participant -> participant.getUser().getId().equals(user.getId()))
                .findFirst()
                .orElseThrow();
    }
}
