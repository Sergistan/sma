package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.kafkaproducerforsma.dto.request.CreateChatRequest;
import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ChatNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.ChatMapper;
import com.utochkin.kafkaproducerforsma.mappers.MessageMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ChatParticipant;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.MessageRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.AdminAccessChecker;
import com.utochkin.kafkaproducerforsma.security.CurrentUserProvider;
import com.utochkin.kafkaproducerforsma.security.SecurityUtils;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Сервис чатов: создание, вступление/выход, история сообщений.
 * Чат — всегда между друзьями и максимум на двоих.
 *
 * Правило «один чат на пару пользователей» держится на том, что выход из
 * чата не удаляет строку участия, а помечает её статусом LEFT:
 * - чат пары находится по всем строкам участия, включая вышедших, поэтому
 *   повторное создание чата для той же пары возвращает существующий чат, а
 *   не создаёт второй (findCommonChat);
 * - вернуться в чат может только тот, кто его покинул (строка участия со
 *   статусом LEFT): посторонний в чат не попадает, иначе у пары появился бы
 *   второй чат.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class ChatServiceImpl implements ChatService {

    private final ChatRepository chatRepository;
    private final MessageRepository messageRepository;
    private final ChatMapper chatMapper;
    private final MessageMapper messageMapper;
    // Блокировки строк участников для createChat (SELECT FOR UPDATE).
    private final UserRepository userRepository;
    // Общая проверка прав администратора (одна на User/Chat/Post сервисы).
    private final AdminAccessChecker adminAccessChecker;
    // Текущий аутентифицированный пользователь (общий компонент сервисов).
    private final CurrentUserProvider currentUserProvider;

    // Возвращает чат по id; читать можно только его участникам.
    // Последнее сообщение берётся из денормализованного поля chats.last_message:
    // MessageServiceImpl обновляет его в той же транзакции при каждой операции
    // с сообщениями, поэтому оно всегда актуально — отдельный запрос не нужен.
    @Transactional(readOnly = true)
    @Override
    public ChatResponse getChatById(Long chatId) {
        Chat chat = requireChatMember(chatId);
        return chatMapper.toResponse(chat);
    }

    // Создание чата: один из участников — текущий пользователь, оба — друзья.
    // Если у пары уже есть чат, второй не создаётся: вместо этого выходивший
    // из чата пользователь возвращается в существующий (тот же chatId и та же
    // история сообщений).
    @Override
    public ChatResponse createChat(CreateChatRequest request) {
        if (request.getFirstUserId().equals(request.getSecondUserId())) {
            throw new BadInputDataException("Нельзя создать чат с самим собой");
        }

        String username = SecurityUtils.currentUsername();

        // Строки обоих участников блокируются SELECT FOR UPDATE в порядке
        // возрастания id (единый порядок обхода исключает взаимоблокировки):
        // параллельные createChat одной и той же пары сериализуются, и второй
        // запрос увидит уже созданный чат вместо дубликата.
        Long firstId = Math.min(request.getFirstUserId(), request.getSecondUserId());
        Long secondId = Math.max(request.getFirstUserId(), request.getSecondUserId());
        User firstUser = userRepository.findByIdForUpdate(firstId).orElseThrow(UserNotFoundException::new);
        User secondUser = userRepository.findByIdForUpdate(secondId).orElseThrow(UserNotFoundException::new);

        if (!username.equals(firstUser.getName()) && !username.equals(secondUser.getName())) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }

        if (!firstUser.getFriends().contains(secondUser)) {
            throw new BadInputDataException("Эти пользователи не могут иметь общий чат");
        }

        // Чат пары ищется по ВСЕМ строкам участия, включая вышедших: пока
        // чат жив, он остаётся единственным чатом этой пары.
        Optional<Chat> existingChat = chatRepository.findCommonChat(firstUser.getId(), secondUser.getId());
        if (existingChat.isPresent()) {
            return returnToExistingChat(existingChat.get(), username);
        }

        // Участники назначаются здесь: запрос несёт только их id.
        Chat chat = Chat.builder()
                .createdAt(LocalDateTime.now())
                .build();
        // Чат сохраняется первым: id нужен строкам участия (составной ключ).
        chatRepository.save(chat);
        chat.addParticipant(firstUser);
        chat.addParticipant(secondUser);

        log.info("Чат id={} создан между пользователями id={} и id={}", chat.getId(), firstUser.getId(), secondUser.getId());
        return chatMapper.toResponse(chat);
    }

    // Чат пары уже есть: второй не создаётся. Вернуться в существующий чат
    // может только тот, кто его покинул (строка участия со статусом LEFT) —
    // его участие восстанавливается, chatId и история сообщений сохраняются.
    // Посторонний и активный участник получают отказ: второй чат для пары
    // нарушил бы правило «один чат между двумя уникальными пользователями».
    private ChatResponse returnToExistingChat(Chat chat, String username) {
        Optional<ChatParticipant> participant = participantByName(chat, username);
        if (participant.isPresent() && participant.get().getStatus() == ParticipantStatus.LEFT) {
            ChatParticipant left = participant.get();
            left.setStatus(ParticipantStatus.ACTIVE);
            left.setLeftAt(null);
            log.info("Пользователь {} вернулся в чат id={}", username, chat.getId());
            return chatMapper.toResponse(chat);
        }
        throw new BadInputDataException("У этих пользователей уже есть общий чат");
    }

    // Удаление чата: доступно участникам пары.
    // Метод вызывается двумя путями:
    // 1) напрямую из ChatController — HTTP-запрос участника чата;
    // 2) из FriendDeletedEventListener при событии FriendDeletedEvent,
    //    то есть автоматически при удалении друга.
    // Проверка участия проходит в обоих случаях: слушатель AFTER_COMMIT
    // выполняется синхронно в потоке исходного запроса, поэтому
    // SecurityContext ещё содержит пользователя, удалившего друга.
    // Удалить чат может и вышедший из него участник: разрыв дружбы
    // приходит как раз от того, кто мог уже покинуть чат.
    @Override
    public void deleteChatById(Long chatId) {
        Chat chat = requireChat(chatId);
        if (participantByName(chat, SecurityUtils.currentUsername()).isEmpty()) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
        chatRepository.deleteById(chatId);
        log.info("Чат id={} удалён", chatId);
    }

    // Возврат в чат: только пользователь, который этот чат покинул.
    // Посторонний в чат не вступает — иначе у пары «вошедший — оставшийся»
    // появился бы второй чат.
    @Override
    public Long joinChat(Long chatId) {
        User user = currentUserProvider.currentUser();

        // Строка чата блокируется SELECT FOR UPDATE: параллельные joinChat
        // сериализуются, и вторая попытка увидит уже восстановленного участника.
        Chat chat = requireChatForUpdate(chatId);

        Optional<ChatParticipant> participant = participantOf(chat, user);
        if (participant.isPresent()) {
            ChatParticipant member = participant.get();
            if (member.getStatus() == ParticipantStatus.ACTIVE) {
                throw new BadInputDataException("Пользователь уже состоит в этом чате");
            }
            // Возврат: вышедший участник восстанавливает своё участие.
            // Второй участник должен остаться в чате, а дружба — сохраниться
            // (при разрыве дружбы чат удаляется событием FriendDeletedEvent).
            User other = otherActiveMember(chat, user);
            if (other == null) {
                throw new BadInputDataException("В чате не осталось активных участников");
            }
            User lockedOther = userRepository.findByIdForUpdate(other.getId()).orElseThrow(UserNotFoundException::new);
            if (!lockedOther.getFriends().contains(user)) {
                throw new ForbiddenException("Ошибка: доступ запрещён!");
            }
            member.setStatus(ParticipantStatus.ACTIVE);
            member.setLeftAt(null);
            log.info("Пользователь id={} вернулся в чат id={}", user.getId(), chatId);
            return user.getId();
        }

        // Посторонний: в чат может вернуться только тот, кто его покинул.
        throw new ForbiddenException("В этот чат может вернуться только пользователь, который его покинул");
    }

    // Выход из чата: связь не удаляется, ей ставится статус LEFT — по этой
    // строке находится чат пары, поэтому повторное создание чата не создаст
    // второй. Когда активных участников не осталось — чат удаляется целиком,
    // и пара освобождается для нового чата.
    @Override
    public Long leaveChat(Long chatId) {
        User user = currentUserProvider.currentUser();

        // Блокировка нужна не самой пометке выхода (она идемпотентна), а
        // ветке «ушёл последний»: проверка «остались ли активные участники»
        // -> deleteById — это read-check-act. Без SELECT FOR UPDATE
        // одновременный выход обоих участников оставит чат-сироту: каждый
        // увидит второго ещё в составе и не удалит чат. С блокировкой
        // выходы сериализуются, и последний действительно удалит чат.
        Chat chat = requireChatForUpdate(chatId);

        Optional<ChatParticipant> participant = participantOf(chat, user);
        if (participant.isEmpty()) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }

        ChatParticipant member = participant.get();
        if (member.getStatus() == ParticipantStatus.LEFT) {
            throw new BadInputDataException("Пользователь уже покинул этот чат");
        }

        member.setStatus(ParticipantStatus.LEFT);
        member.setLeftAt(LocalDateTime.now());

        if (chat.getParticipants().stream().noneMatch(p -> p.getStatus() == ParticipantStatus.ACTIVE)) {
            chatRepository.deleteById(chatId);
            log.info("Пользователь id={} покинул чат id={}: активных участников не осталось, чат удалён", user.getId(), chatId);
        } else {
            log.info("Пользователь id={} покинул чат id={}", user.getId(), chatId);
        }
        return user.getId();
    }

    // Последнее сообщение чата; читать может только активный участник.
    @Transactional(readOnly = true)
    @Override
    public String getLastMessage(Long chatId) {
        checkMembership(chatId);
        return messageRepository.getLastMessageFromChat(chatId);
    }

    // История сообщений чата, постранично; читать может только активный участник.
    @Transactional(readOnly = true)
    @Override
    public List<MessageResponse> getAllMessagesInChat(Long chatId, Pageable pageable) {
        checkMembership(chatId);
        return messageMapper.toListResponse(messageRepository.getMessagesInChat(chatId, pageable).getContent());
    }

    // Все чаты: только для администратора, постранично.
    @Transactional(readOnly = true)
    @Override
    public List<ChatResponse> getAllChats(Pageable pageable) {
        adminAccessChecker.checkAdminAccess();
        return chatMapper.toListResponse(chatRepository.findAll(pageable).getContent());
    }

    // Чаты текущего пользователя: и те, где он сейчас состоит, и те, из
    // которых вышел. Вторые нужны, чтобы найти id чата и вернуться в него
    // (POST /api/v1/chats/{chatId}/members): вышедший не видит чата в
    // общих списках, а потерять переписку из-за одного выхода нельзя.
    // Статус участия (ACTIVE/LEFT) — в ответе: по нему клиент знает, что
    // показывать — чат или кнопку «вернуться».
    @Transactional(readOnly = true)
    @Override
    public List<MyChatResponse> getMyChats(Pageable pageable) {
        Long userId = currentUserProvider.currentUser().getId();
        return chatRepository.findChatsOfUser(userId, pageable).stream()
                .map(chat -> chatMapper.toMyResponse(chat, chat.statusOf(userId)))
                .toList();
    }

    // Участник ли пользователь username в чате chatId — делегирует
    // repository-методу (один SQL, без загрузки сущностей). Вызывается
    // ChatSubscriptionInterceptor'ом при WebSocket-подписке SUBSCRIBE
    // /chat/{id}; проверку доступа REST-read-операций выполняет соседний
    // приватный checkMembership.
    @Transactional(readOnly = true)
    @Override
    public boolean isChatMember(Long chatId, String username) {
        return chatRepository.isParticipant(chatId, username, ParticipantStatus.ACTIVE);
    }

    // Проверка доступа read-операций (последнее сообщение, история):
    // участник определяется одним SQL-запросом (count) без загрузки чата
    // и его участников. Не участник? Уточняем: чата нет вовсе -> 404,
    // чат существует, но доступ закрыт -> 403. Вышедший из чата (LEFT)
    // доступом к переписке не обладает — так же, как и посторонний.
    private void checkMembership(Long chatId) {
        if (!chatRepository.isParticipant(chatId, SecurityUtils.currentUsername(), ParticipantStatus.ACTIVE)) {
            if (!chatRepository.existsById(chatId)) {
                throw new ChatNotFoundException();
            }
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
    }

    // Проверяет, что текущий пользователь — активный участник чата;
    // возвращает чат. Имя текущего пользователя вычисляется до стрима:
    // даже у чата без участников обращение к security-контексту должно
    // происходить всегда.
    private Chat requireChatMember(Long chatId) throws ForbiddenException, ChatNotFoundException {
        Chat chat = requireChat(chatId);
        String username = SecurityUtils.currentUsername();
        boolean activeMember = chat.getParticipants().stream()
                .anyMatch(participant -> participant.getStatus() == ParticipantStatus.ACTIVE
                        && participant.getUser().getName().equals(username));
        if (!activeMember) {
            throw new ForbiddenException("Ошибка: доступ запрещён!");
        }
        return chat;
    }

    // Чат по id; 404, если не найден.
    private Chat requireChat(Long chatId) {
        return chatRepository.findById(chatId).orElseThrow(ChatNotFoundException::new);
    }

    // Чат по id с блокировкой строки (SELECT FOR UPDATE) — для операций,
    // меняющих состав участников; 404, если не найден.
    private Chat requireChatForUpdate(Long chatId) {
        return chatRepository.findChatByIdForUpdate(chatId).orElseThrow(ChatNotFoundException::new);
    }

    // Строка участия пользователя в чате (любого статуса).
    private Optional<ChatParticipant> participantOf(Chat chat, User user) {
        return chat.getParticipants().stream()
                .filter(participant -> participant.getUser() != null
                        && participant.getUser().getId().equals(user.getId()))
                .findFirst();
    }

    // Строка участия пользователя по имени — для операций, где известен
    // только текущий пользователь из security-контекста.
    private Optional<ChatParticipant> participantByName(Chat chat, String username) {
        return chat.getParticipants().stream()
                .filter(participant -> participant.getUser() != null
                        && participant.getUser().getName().equals(username))
                .findFirst();
    }

    // Другой участник чата, который сейчас в нём (не вышедший).
    private User otherActiveMember(Chat chat, User user) {
        return chat.getParticipants().stream()
                .filter(participant -> participant.getStatus() == ParticipantStatus.ACTIVE)
                .map(ChatParticipant::getUser)
                .filter(member -> !member.getId().equals(user.getId()))
                .findFirst()
                .orElse(null);
    }
}
