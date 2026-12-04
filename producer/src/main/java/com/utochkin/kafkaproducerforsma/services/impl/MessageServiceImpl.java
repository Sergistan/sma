package com.utochkin.kafkaproducerforsma.services.impl;


import com.utochkin.kafkaproducerforsma.dto.ChatDto;
import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.dto.UpdateMessageDto;
import com.utochkin.kafkaproducerforsma.dto.request.MessageDeleteIdRequest;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.ChatNotFoundException;
import com.utochkin.kafkaproducerforsma.exceptions.MessageNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.ChatMapper;
import com.utochkin.kafkaproducerforsma.mappers.MessageMapper;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.MessageRepository;
import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import com.utochkin.kafkaproducerforsma.services.interfaces.MessageService;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@Slf4j
@RequiredArgsConstructor
public class MessageServiceImpl implements MessageService {

    private final MessageRepository messageRepository;
    private final UserService userService;
    private final ChatService chatService;
    private final MessageMapper messageMapper;
    private final ChatMapper chatMapper;
    private final ChatRepository chatRepository;

    @Override
    public MessageDto addMessage(Long chatId, MessageDto messageDto, String senderName) {
        User sender = userService.findByName(senderName);
        ChatDto chatDto = chatService.getChatByIdUnchecked(chatId);
        requireChatMembership(sender, chatDto);

        Chat chat = chatMapper.toChat(chatDto);
        Message message = messageMapper.toMessage(messageDto, sender, chat);

        messageRepository.save(message);
        refreshLastMessageAtChat(chatId);

        return messageMapper.toMessageDto(message);
    }

    // Удалять сообщение может только его автор и только из чата, в адрес
    // которого пришла команда: chatId берётся из пути назначения
    // (@DestinationVariable), а не из тела фрейма — иначе участник одного
    // чата мог бы удалить своё старое сообщение в чужом чате.
    @Override
    public MessageDeleteIdRequest deleteMessage(Long chatId, MessageDeleteIdRequest messageDeleteIdRequest, String senderName) {
        User sender = requireChatParticipant(senderName, chatId);

        Message message = requireOwnedMessage(messageDeleteIdRequest.getIdMessage(), sender, chatId);

        messageRepository.delete(message);

        refreshLastMessageAtChat(chatId);

        log.info("Message with id = {} deleted.", messageDeleteIdRequest.getIdMessage());
        return new MessageDeleteIdRequest(messageDeleteIdRequest.getIdMessage(), chatId, true);
    }

    // Редактировать сообщение может только его автор и только в чате
    // сообщения (chatId из пути назначения, не из тела фрейма).
    @Override
    public UpdateMessageDto updateMessage(Long chatId, UpdateMessageDto updateMessageDto, String senderName) {
        User sender = requireChatParticipant(senderName, chatId);

        Message message = requireOwnedMessage(updateMessageDto.getId(), sender, chatId);

        Message updatedMessage = messageMapper.update(message, updateMessageDto);
        messageRepository.save(updatedMessage);

        refreshLastMessageAtChat(chatId);

        log.info("Message with id = {} updated.", updatedMessage.getId());
        UpdateMessageDto updatedMessageDto = messageMapper.toUpdateMessageDto(updatedMessage);
        updatedMessageDto.setUpdated(true);
        updatedMessageDto.setSenderName(senderName);
        return updatedMessageDto;
    }

    // Отправитель должен быть участником чата; возвращает его.
    private User requireChatParticipant(String senderName, Long chatId) {
        User sender = userService.findByName(senderName);
        ChatDto chatDto = chatService.getChatByIdUnchecked(chatId);
        requireChatMembership(sender, chatDto);
        return sender;
    }

    // Отправитель должен быть участником чата.
    private void requireChatMembership(User sender, ChatDto chatDto) {
        if (!chatDto.getUsers().contains(sender)) {
            throw new BadInputDataException("Отправитель не состоит в этом чате");
        }
    }

    // Сообщение по id с двумя проверками до любых изменений: оно принадлежит
    // чату, в адрес которого пришла команда (chatId из пути), и указанный
    // пользователь — его автор. Сообщения «сироты» (чат уже удалён) и
    // сообщения чужих чатов отклоняются.
    private Message requireOwnedMessage(Long messageId, User sender, Long chatId) {
        Message message = messageRepository.findById(messageId).orElseThrow(MessageNotFoundException::new);
        if (message.getChat() == null || !message.getChat().getId().equals(chatId)) {
            throw new BadInputDataException("Сообщение не принадлежит этому чату");
        }
        if (message.getSender() == null || !message.getSender().getName().equals(sender.getName())) {
            throw new BadInputDataException("Отправитель не является автором сообщения");
        }
        return message;
    }

    // Обновляет кэш последнего сообщения в самом чате.
    private void refreshLastMessageAtChat(Long chatId) {
        Chat chat = chatRepository.findById(chatId).orElseThrow(ChatNotFoundException::new);
        chat.setLastMessage(messageRepository.getLastMessageFromChat(chatId));
        chatRepository.save(chat);
    }
}
