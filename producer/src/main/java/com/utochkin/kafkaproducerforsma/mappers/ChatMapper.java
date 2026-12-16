package com.utochkin.kafkaproducerforsma.mappers;


import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/**
 * Маппер чатов: сущность -> ответ. Id участников выдаются в детерминированном
 * порядке (сортировка по id), а не в случайном порядке HashSet.
 */
@Mapper(componentModel = "spring")
public interface ChatMapper {

    // Сущность -> ответ. В memberIds попадают только участники со статусом
    // ACTIVE: вышедший из чата пользователь теряет к нему доступ. Пустой
    // список участников — штатная ситуация, исключение не бросается.
    @Mapping(target = "memberIds", expression = "java(chat.getActiveMemberIds())")
    ChatResponse toResponse(Chat chat);

    List<ChatResponse> toListResponse(List<Chat> chats);

    // Чат в списке чатов пользователя. Статус участия самого пользователя
    // приходит параметром: он зависит от того, кто смотрит список, и в
    // самой сущности чата не хранится.
    @Mapping(target = "memberIds", expression = "java(chat.getActiveMemberIds())")
    MyChatResponse toMyResponse(Chat chat, ParticipantStatus status);
}
