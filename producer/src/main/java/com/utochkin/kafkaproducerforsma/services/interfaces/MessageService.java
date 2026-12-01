package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.dto.UpdateMessageDto;
import com.utochkin.kafkaproducerforsma.dto.request.MessageDeleteIdRequest;

public interface MessageService {

    MessageDto addMessage(Long chatId, MessageDto messageDTO, String senderName);

    UpdateMessageDto update(UpdateMessageDto updateMessageDto, String senderName);

    MessageDeleteIdRequest deleteById(MessageDeleteIdRequest messageDeleteIdRequest, String senderName);
}
