package com.utochkin.kafkaproducerforsma.services.impl;


import com.utochkin.kafkaproducerforsma.dto.request.DeleteMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.SendMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.UpdateMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.response.DeleteMessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UpdateMessageResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ChatNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.MessageNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.MessageMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.MessageRepository;
import com.utochkin.kafkaproducerforsma.services.interfaces.MessageService;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Бизнес-логика сообщений чата: отправка, редактирование и удаление.
 * Любая команда требует, чтобы отправитель был участником чата, а удалить
 * или изменить сообщение может только его автор; chatId при этом берётся
 * из пути назначения STOMP-фрейма (@DestinationVariable), а не из тела,
 * чтобы участник одного чата не мог трогать сообщения чужого. После каждой
 * операции обновляется кэш последнего сообщения в чате (lastMessage).
 */
@Service
@Transactional
@Slf4j
@RequiredArgsConstructor
public class MessageServiceImpl implements MessageService {

    private final MessageRepository messageRepository;
    private final UserService userService;
    private final MessageMapper messageMapper;
    private final ChatRepository chatRepository;

    // Отправка: sender берётся из Principal (подменить из тела нельзя),
    // членство в чате проверяется до сохранения; после — кэш lastMessage.
    @Override
    public MessageResponse addMessage(Long chatId, SendMessageRequest request, String senderName) {
        User sender = userService.findByName(senderName);
        Chat chat = requireChatWithMember(sender, chatId);

        Message message = messageMapper.toMessage(request, sender, chat);

        messageRepository.save(message);
        refreshLastMessageAtChat(chat);

        return messageMapper.toResponse(message);
    }

    // Удалять сообщение может только его автор и только из чата, в адрес
    // которого пришла команда: chatId берётся из пути назначения
    // (@DestinationVariable), а не из тела фрейма — иначе участник одного
    // чата мог бы удалить своё старое сообщение в чужом чате.
    @Override
    public DeleteMessageResponse deleteMessage(Long chatId, DeleteMessageRequest request, String senderName) {
        User sender = userService.findByName(senderName);
        Chat chat = requireChatWithMember(sender, chatId);

        Message message = requireOwnedMessage(request.getMessageId(), sender, chatId);

        messageRepository.delete(message);

        refreshLastMessageAtChat(chat);

        log.info("Сообщение с id = {} удалено.", request.getMessageId());
        return new DeleteMessageResponse(request.getMessageId(), chatId, true);
    }

    // Редактировать сообщение может только его автор и только в чате
    // сообщения (chatId из пути назначения, не из тела фрейма).
    @Override
    public UpdateMessageResponse updateMessage(Long chatId, UpdateMessageRequest request, String senderName) {
        User sender = userService.findByName(senderName);
        Chat chat = requireChatWithMember(sender, chatId);

        Message message = requireOwnedMessage(request.getId(), sender, chatId);

        // Сущность managed: изменённый текст уйдёт в БД dirty checking'ом
        // при коммите транзакции, явный save не нужен.
        Message updatedMessage = messageMapper.update(message, request);

        refreshLastMessageAtChat(chat);

        log.info("Сообщение с id = {} обновлено.", updatedMessage.getId());
        UpdateMessageResponse response = messageMapper.toUpdateResponse(updatedMessage);
        response.setUpdated(true);
        return response;
    }

    // Чат, в котором состоит отправитель; иначе 404 (чата нет) или 403
    // (отправитель не участник — как в ChatServiceImpl). Сравнение идёт
    // по id, а не по ссылке на сущность: состав участников мог загрузиться
    // в другом контексте. Учитывается только статус ACTIVE: вышедший
    // из чата пользователь писать в него не может.
    private Chat requireChatWithMember(User sender, Long chatId) {
        Chat chat = chatRepository.findById(chatId).orElseThrow(ChatNotFoundException::new);
        boolean activeMember = chat.getParticipants().stream()
                .anyMatch(participant -> participant.getStatus() == ParticipantStatus.ACTIVE
                        && participant.getUser().getId().equals(sender.getId()));
        if (!activeMember) {
            throw new ForbiddenException("Отправитель не состоит в этом чате");
        }
        return chat;
    }

    // Сообщение по id с двумя проверками до любых изменений: оно принадлежит
    // чату, в адрес которого пришла команда (chatId из пути), и указанный
    // пользователь — его автор. Отказ — 403, как у проверки участия: это
    // доступ к чужому ресурсу, а не битые данные. Сообщения «сироты» (чат
    // уже удалён) и сообщения чужих чатов отклоняются.
    private Message requireOwnedMessage(Long messageId, User sender, Long chatId) {
        Message message = messageRepository.findById(messageId).orElseThrow(MessageNotFoundException::new);
        if (message.getChat() == null || !message.getChat().getId().equals(chatId)) {
            throw new ForbiddenException("Сообщение не принадлежит этому чату");
        }
        if (message.getSender() == null || !message.getSender().getName().equals(sender.getName())) {
            throw new ForbiddenException("Отправитель не является автором сообщения");
        }
        return message;
    }

    // Обновляет кэш последнего сообщения в самом чате. Чат передаётся уже
    // загруженным в этой транзакции (managed): сеттер закоммитит dirty
    // checking, повторный findById и явный save не нужны. Native-запрос
    // последнего сообщения видит незафлушенные изменения текущей транзакции
    // (авто-флаш Hibernate) — закреплено тестом
    // MessageRepositoryTest.nativeLastMessageSeesPendingChanges.
    private void refreshLastMessageAtChat(Chat chat) {
        chat.setLastMessage(messageRepository.getLastMessageFromChat(chat.getId()));
    }
}
