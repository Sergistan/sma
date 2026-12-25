package com.utochkin.kafkaproducerforsma.mappers;


import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/**
 * Маппер чатов: сущность -> ответ. Идентификаторы участников выдаются в
 * детерминированном порядке (сортировка по id), а не в случайном порядке HashSet.
 */
@Mapper(componentModel = "spring")
public interface ChatMapper {

    // Сущность -> ответ. В memberIds попадают только участники со статусом
    // ACTIVE: вышедший из чата пользователь теряет к нему доступ. Пустой
    // список участников — штатная ситуация, исключение не бросается.
    @Mapping(target = "memberIds", expression = "java(chat.getActiveMemberIds())")
    ChatResponse toResponse(Chat chat);

    // Список чатов -> список ответов: участники каждого чата так же
    // фильтруются по статусу ACTIVE.
    List<ChatResponse> toListResponse(List<Chat> chats);

    // Чат в списке чатов пользователя: статус участия самого пользователя
    // приходит параметром, потому что в сущности чата он не хранится. Проверка
    // chat на null обязательна: MapStruct проверяет на null ВСЕ параметры сразу.
    @Mapping(target = "memberIds", expression = "java(chat == null ? null : chat.getActiveMemberIds())")
    MyChatResponse toMyResponse(Chat chat, ParticipantStatus status);
}
