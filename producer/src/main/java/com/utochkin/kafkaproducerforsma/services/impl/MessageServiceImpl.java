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

    // Удалять сообщение может только его автор: запись сначала загружается из БД,
    // и владелец проверяется до каких-либо изменений.
    @Override
    public MessageDeleteIdRequest deleteMessage(MessageDeleteIdRequest messageDeleteIdRequest, String senderName) {
        User sender = requireChatParticipant(senderName, messageDeleteIdRequest.getIdChat());

        Message message = requireOwnedMessage(messageDeleteIdRequest.getIdMessage(), sender);

        messageRepository.delete(message);

        refreshLastMessageAtChat(messageDeleteIdRequest.getIdChat());

        log.info("Message with id = {} deleted.", messageDeleteIdRequest.getIdMessage());
        return new MessageDeleteIdRequest(messageDeleteIdRequest.getIdMessage(), messageDeleteIdRequest.getIdChat(), true);
    }

    // Редактировать сообщение может только его автор.
    @Override
    public UpdateMessageDto updateMessage(UpdateMessageDto updateMessageDto, String senderName) {
        User sender = requireChatParticipant(senderName, updateMessageDto.getChatId());

        Message message = requireOwnedMessage(updateMessageDto.getId(), sender);

        Message updatedMessage = messageMapper.update(message, updateMessageDto);
        messageRepository.save(updatedMessage);

        refreshLastMessageAtChat(updateMessageDto.getChatId());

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

    // Сообщение по id с проверкой, что указанный пользователь — его автор.
    private Message requireOwnedMessage(Long messageId, User sender) {
        Message message = messageRepository.findById(messageId).orElseThrow(MessageNotFoundException::new);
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
