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

        User user = userService.findByName(senderName);
        ChatDto chatDto = chatService.getChatByIdFromMessageDto(chatId);
        if (!chatDto.getUsers().contains(user)){
            throw new BadInputDataException("Your name is incorrect!");
        }

        Chat chat = chatMapper.toChat(chatDto);
        Message message = messageMapper.toMessage(messageDto, user, chat);

        messageRepository.save(message);
        setAndSaveLastMessageAtChatById(chatId);

        return messageMapper.toMessageDto(message);
    }

    // Удалять сообщение может только его автор: запись сначала загружается из БД,
    // и владелец проверяется до каких-либо изменений.
    @Override
    public MessageDeleteIdRequest deleteById(MessageDeleteIdRequest messageDeleteIdRequest, String senderName) {
        User user = userService.findByName(senderName);
        ChatDto chatDto = chatService.getChatByIdFromMessageDto(messageDeleteIdRequest.getIdChat());
        if (!chatDto.getUsers().contains(user)){
            throw new BadInputDataException("Your name is incorrect!");
        }

        Message message = messageRepository.findById(messageDeleteIdRequest.getIdMessage())
                .orElseThrow(MessageNotFoundException::new);
        if (message.getSender() == null || !message.getSender().getName().equals(user.getName())) {
            throw new BadInputDataException("You can delete only your own messages!");
        }

        messageRepository.delete(message);

        setAndSaveLastMessageAtChatById(messageDeleteIdRequest.getIdChat());

        log.info("Message with id = {} deleted.", messageDeleteIdRequest.getIdMessage());
        return new MessageDeleteIdRequest(messageDeleteIdRequest.getIdMessage(), messageDeleteIdRequest.getIdChat(), true);
    }

    @Override
    public UpdateMessageDto update(UpdateMessageDto updateMessageDto, String senderName) {
        User user = userService.findByName(senderName);
        ChatDto chatDto = chatService.getChatByIdFromMessageDto(updateMessageDto.getChatId());
        if (!chatDto.getUsers().contains(user)){
            throw new BadInputDataException("Your name is incorrect!");
        }

        Message message = messageRepository.findById(updateMessageDto.getId())
                .orElseThrow(MessageNotFoundException::new);
        if (message.getSender() == null || !message.getSender().getName().equals(user.getName())) {
            throw new BadInputDataException("You can update only your own messages!");
        }

        Message updateMessage = messageMapper.update(message, updateMessageDto);
        messageRepository.save(updateMessage);

        setAndSaveLastMessageAtChatById(updateMessageDto.getChatId());

        log.info("Message with id = {} updated.", updateMessage.getId());
        UpdateMessageDto updateMessageDtoAfterSave = messageMapper.toUpdateMessageDto(updateMessage);
        updateMessageDtoAfterSave.setUpdated(true);
        updateMessageDtoAfterSave.setSenderName(senderName);
        return updateMessageDtoAfterSave;
    }

    void setAndSaveLastMessageAtChatById(Long chatId){
        Chat chat = chatRepository.findById(chatId).orElseThrow(ChatNotFoundException::new);
        chat.setLastMessage(messageRepository.getLastMessageFromChat(chatId));
        chatRepository.save(chat);
    }
}
