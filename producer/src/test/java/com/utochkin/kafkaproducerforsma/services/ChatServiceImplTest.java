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

    // SecurityContextHolder — thread-local: контекст, оставленный после
    // теста, «протекает» в тесты, идущие позже в том же потоке (JwtTokenFilter
    // в MockMvc пишет аутентификацию в оставленный мок — и она теряется).
    // Чистим после каждого теста.
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    // Участник получает чат.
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

    @Test
    // Чужой чат -> Forbidden.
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

    @Test
    // Вышедший из чата доступа к переписке не получает: его участие
    // помечено LEFT, а активным участником он уже не является.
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

    @Test
    // Создание чата между друзьями.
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

        // createChat блокирует строки участников в порядке возрастания id.
        when(userRepository.findByIdForUpdate(user1.getId())).thenReturn(Optional.of(user1));
        when(userRepository.findByIdForUpdate(user2.getId())).thenReturn(Optional.of(user2));

        Assertions.assertEquals(user1.getFriends(), Set.of(user2));

        ChatResponse chatResponse = new ChatResponse(1L, LocalDateTime.now(), "Msg", List.of(user1.getId(), user2.getId()));

        when(chatMapper.toResponse(any(Chat.class))).thenReturn(chatResponse);

        Assertions.assertEquals(chatResponse, chatService.createChat(request));
    }

    @Test
    // Создание без участия текущего пользователя -> Forbidden.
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

    @Test
    // Не-друзья не могут создать чат -> BadInputData.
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

    @Test
    // Чат «с самим собой» -> BadInputData ещё до обращений к БД.
    void createChatYourself() {
        CreateChatRequest chatDto = new CreateChatRequest(1L, 1L);
        Assertions.assertThrows(BadInputDataException.class, () -> chatService.createChat(chatDto));
    }

    @Test
    // Повторное создание чата активным участником -> BadInputData.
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

    @Test
    // Чат пары уже есть, а текущий пользователь из него вышел: второй чат
    // не создаётся — пользователь возвращается в существующий (тот же
    // chatId, та же история сообщений).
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

    @Test
    // Удаление чата участником.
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

    @Test
    // Удаление чужого чата -> Forbidden.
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

    @Test
    // Удалить чат может и вышедший из него участник: разрыв дружбы
    // приходит как раз от того, кто мог уже покинуть чат.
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

    @Test
    // Возврат в чат: вышедший участник восстанавливает своё участие.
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

    @Test
    // Активный участник не вступает повторно -> BadInputData.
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

    @Test
    // Посторонний в чат не вступает: вернуться может только тот, кто этот
    // чат покинул, — иначе у пары появился бы второй чат.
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

    @Test
    // Разрыв дружбы до возвращения -> Forbidden: в чат возвращаются только
    // друзья.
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

    @Test
    // Выход из чата: строка участия остаётся, ей ставится статус LEFT.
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

    @Test
    // Выход из чужого чата -> Forbidden.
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

    @Test
    // Повторный выход из чата -> BadInputData.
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

    @Test
    // Активных участников не осталось — чат удаляется: пара освобождается
    // для нового чата.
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

    @Test
    // Последнее сообщение чата.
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

    @Test
    // Чужой чат -> Forbidden.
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

    @Test
    // Чата нет вовсе -> 404 (не 403).
    void getLastMessageChatNotFound() {
        doReturn("Sergey").when(authentication).getName();
        doReturn(authentication).when(securityContext).getAuthentication();
        SecurityContextHolder.setContext(securityContext);
        when(chatRepository.isParticipant(1L, "Sergey", ParticipantStatus.ACTIVE)).thenReturn(false);
        when(chatRepository.existsById(1L)).thenReturn(false);

        Assertions.assertThrows(ChatNotFoundException.class, () -> chatService.getLastMessage(1L));
    }

    @Test
    // История сообщений чата.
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

    @Test
    // Чужая история -> Forbidden.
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

    @Test
    // Все чаты (только ADMIN).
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

    @Test
    // Чаты текущего пользователя: и активные, и те, из которых он вышел.
    // У каждого — свой статус участия: вышедший знает, что чат можно открыть
    // заново (POST /chats/{chatId}/members).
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

    @Test
    // Не-админ -> Forbidden.
    void getAllChatsAccessDenied() {
        // Проверка прав отклоняет не-администратора.
        doThrow(ForbiddenException.class).when(adminAccessChecker).checkAdminAccess();

        Assertions.assertThrows(ForbiddenException.class, () -> chatService.getAllChats(PageRequest.of(0, 10)));
    }

    // Строка участия пользователя в чате.
    private static ChatParticipant participantOf(Chat chat, User user) {
        return chat.getParticipants().stream()
                .filter(participant -> participant.getUser().getId().equals(user.getId()))
                .findFirst()
                .orElseThrow();
    }
}
