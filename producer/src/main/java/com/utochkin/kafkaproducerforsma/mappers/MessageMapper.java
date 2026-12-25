package com.utochkin.kafkaproducerforsma.mappers;


import com.utochkin.kafkaproducerforsma.dto.request.SendMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.UpdateMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UpdateMessageResponse;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.User;
import org.mapstruct.*;

import java.time.LocalDateTime;
import java.util.List;

/**
 * MapStruct-маппер сообщений чата: запрос -> сущность и сущность -> ответ.
 * При создании сообщения автор и чат подставляются из параметров, sentAt
 * проставляется как текущее время; при редактировании sentAt игнорируется,
 * чтобы время создания не менялось; при маппинге в ответ sentAt берётся из
 * сущности по имени поля. Нулевые поля в UpdateMessageRequest не затирают
 * значения сущности (NullValueCheckStrategy.ALWAYS).
 */
@Mapper(componentModel = "spring",
        nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
        nullValueCheckStrategy = NullValueCheckStrategy.ALWAYS,
        imports = {
                LocalDateTime.class
        })
public interface MessageMapper {

    // Запрос -> сущность: id назначает БД, отправителя и чат передаёт сервис.
    @Mapping(target = "sentAt", expression = "java(LocalDateTime.now())")
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "sender", expression = "java(sender)")
    @Mapping(target = "chat", expression = "java(chat)")
    Message toMessage(SendMessageRequest request, User sender, Chat chat);

    // Поле sentAt игнорируется намеренно: редактирование не меняет исходное
    // время создания. Текст маппится через source, а не expression: на
    // выражения MapStruct не генерирует null-проверки, и null не затирает текст.
    @Mapping(target = "text", source = "request.updatedText")
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "sentAt", ignore = true)
    @Mapping(target = "sender", ignore = true)
    @Mapping(target = "chat", ignore = true)
    Message update(@MappingTarget Message message, UpdateMessageRequest request);

    // Поле sentAt маппится из сущности автоматически по имени поля: генерировать
    // его заново нельзя, иначе каждый ответ возвращал бы текущее время.
    @Mapping(target = "chatId", expression = "java(message.getChat().getId())")
    @Mapping(target = "senderName", expression = "java(message.getSender().getName())")
    MessageResponse toResponse(Message message);

    // Признак успешного редактирования выставляет сервис, а не маппер.
    @Mapping(target = "updatedText", expression = "java(message.getText())")
    @Mapping(target = "chatId", expression = "java(message.getChat().getId())")
    @Mapping(target = "senderName", expression = "java(message.getSender().getName())")
    @Mapping(target = "updated", ignore = true)
    UpdateMessageResponse toUpdateResponse(Message message);

    // Список сообщений -> список ответов для ленты чата.
    List<MessageResponse> toListResponse(List<Message> messages);
}
