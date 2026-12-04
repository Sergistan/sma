package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.kafkaproducerforsma.dto.ChatDto;
import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ChatNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.ChatMapper;
import com.utochkin.kafkaproducerforsma.mappers.MessageMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.MessageRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.SecurityUtils;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Сервис чатов: создание, вступление/выход, история сообщений.
 * Чат — всегда между друзьями и максимум на двоих.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ChatServiceImpl implements ChatService {

    private final ChatRepository chatRepository;
    private final MessageRepository messageRepository;
    private final ChatMapper chatMapper;
    private final MessageMapper messageMapper;
    private final UserService userService;
    private final UserRepository userRepository;

    // Возвращает чат по id; читать можно только его участникам.
    @Transactional(readOnly = true)
    @Override
    public ChatDto getChatById(Long chatId) {
        Chat chat = requireChatMember(chatId);
        return toChatDtoWithLastMessage(chat);
    }

    // Вариант для внутреннего использования (WebSocket-путь):
    // без проверки доступа — её выполняет MessageServiceImpl по отправителю.
    @Override
    public ChatDto getChatByIdUnchecked(Long chatId) {
        Chat chat = requireChat(chatId);
        return toChatDtoWithLastMessage(chat);
    }

    // Создание чата: один из участников — текущий пользователь, оба — друзья.
    @Override
    public ChatDto createChat(ChatDto chatDto) {
        String username = SecurityUtils.currentUsername();

        User firstUser = userService.getById(chatDto.getFirstUserId());
        User secondUser = userService.getById(chatDto.getSecondUserId());

        if (!username.equals(firstUser.getName()) && !username.equals(secondUser.getName())) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }

        if (!firstUser.getFriends().contains(secondUser)) {
            throw new BadInputDataException("Эти пользователи не могут иметь общий чат");
        }

        if (firstUser.getChats().stream()
                .anyMatch(chat -> secondUser.getChats().contains(chat))) {
            throw new BadInputDataException("У этих пользователей уже есть общий чат");
        }

        Chat chat = chatMapper.toChat(chatDto);

        chat.setUsers(Set.of(firstUser, secondUser));
        chat.setCreatedAt(LocalDateTime.now());

        chatRepository.save(chat);
        return chatMapper.toDto(chat);
    }

    // Удаление чата: доступно только участникам.
    @Override
    public void deleteChatById(Long chatId) {
        requireChatMember(chatId);
        chatRepository.deleteById(chatId);
    }

    // Вступление в чат: только друг единственного участника, максимум 2 человека.
    @Override
    public Long joinChat(Long chatId) {
        User user = currentUser();

        Chat chat = requireChat(chatId);

        if (chat.getUsers().size() == 2) {
            throw new BadInputDataException("В чате уже два участника");
        }

        User onlyMember = chat.getUsers().stream().findFirst().orElseThrow(UserNotFoundException::new);

        if (!onlyMember.getFriends().contains(user)) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }

        chat.getUsers().add(user);

        chatRepository.save(chat);
        return user.getId();
    }

    // Выход из чата; когда уходит последний — чат удаляется целиком.
    @Override
    public Long leaveChat(Long chatId) {
        User user = currentUser();

        Chat chat = requireChat(chatId);

        if (!chat.getUsers().contains(user)) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }

        chat.getUsers().remove(user);
        if (chat.getUsers().isEmpty()) {
            chatRepository.deleteById(chatId);
        } else {
            chatRepository.save(chat);
        }
        return user.getId();
    }

    // Последнее сообщение чата; читать можно только участникам.
    @Transactional(readOnly = true)
    @Override
    public String getLastMessage(Long chatId) {
        requireChatMember(chatId);
        return messageRepository.getLastMessageFromChat(chatId);
    }

    // То же без проверки доступа (внутренний вызов из WebSocket-пути).
    @Transactional(readOnly = true)
    @Override
    public String getLastMessageUnchecked(Long chatId) {
        return messageRepository.getLastMessageFromChat(chatId);
    }

    // История сообщений чата; читать можно только участникам.
    @Transactional(readOnly = true)
    @Override
    public List<MessageDto> getAllMessagesInChat(Long chatId) {
        requireChatMember(chatId);
        return messageMapper.toListDto(messageRepository.getAllMessagesInChat(chatId));
    }

    // Все чаты: только для администратора, постранично.
    @Transactional(readOnly = true)
    @Override
    public List<ChatDto> getAllChats(Pageable pageable) {
        checkAdminAccess();
        return chatMapper.toListDto(chatRepository.findAll(pageable).getContent());
    }

    // Участник ли пользователь чата — проверка WebSocket-подписки
    // (ChatSubscriptionInterceptor): одним SQL, без загрузки сущностей.
    @Transactional(readOnly = true)
    @Override
    public boolean isChatMember(Long chatId, String username) {
        return chatRepository.isChatMember(chatId, username);
    }

    // Проверяет, что текущий пользователь — участник чата; возвращает чат.
    private Chat requireChatMember(Long chatId) throws ForbiddenException, ChatNotFoundException {
        Chat chat = requireChat(chatId);
        // Имя текущего пользователя вычисляется до стрима: даже у чата без
        // участников обращение к security-контексту должно происходить всегда.
        String username = SecurityUtils.currentUsername();
        Set<User> users = chat.getUsers();
        if (users.stream().map(User::getName).noneMatch(x -> x.equals(username))) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
        return chat;
    }

    // Проверяет, что текущий пользователь — администратор.
    public void checkAdminAccess() throws ForbiddenException {
        String username = SecurityUtils.currentUsername();
        if (userRepository.getAllNameAdmins().stream().noneMatch(x -> x.equals(username))) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
    }

    // Чат по id; 404, если не найден.
    private Chat requireChat(Long chatId) {
        return chatRepository.findById(chatId).orElseThrow(ChatNotFoundException::new);
    }

    // Текущий (аутентифицированный) пользователь; 404, если его нет в БД.
    private User currentUser() {
        return userRepository.findByName(SecurityUtils.currentUsername()).orElseThrow(UserNotFoundException::new);
    }

    // DTO чата с актуальным последним сообщением.
    private ChatDto toChatDtoWithLastMessage(Chat chat) {
        ChatDto chatDto = chatMapper.toDto(chat);
        chatDto.setLastMessage(getLastMessageUnchecked(chat.getId()));
        return chatDto;
    }
}
