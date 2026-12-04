package com.utochkin.kafkaproducerforsma.mappers;


import com.utochkin.kafkaproducerforsma.dto.ChatDto;
import com.utochkin.kafkaproducerforsma.models.Chat;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/**
 * Маппер чатов. Id участников выдаются в детерминированном порядке
 * (сортировка по id): firstUserId — меньший id, secondUserId — больший.
 */
@Mapper(componentModel = "spring")
public interface ChatMapper {
    // DTO -> сущность; участники назначаются в сервисе.
    @Mapping(target = "messages", ignore = true)
    Chat toChat(ChatDto chatDto);

    // Сущность -> DTO; из множества users сначала достаётся меньший id,
    // затем больший — без сортировки HashSet отдавал их в случайном порядке.
    @Mapping(target = "firstUserId", expression = "java(chatDto.getUsers().stream().map(User::getId).sorted().findFirst().get())")
    @Mapping(target = "secondUserId", expression = "java(chatDto.getUsers().stream().map(User::getId).sorted().skip(1).findFirst().orElse(null))")
    ChatDto toDto(Chat chat);

    List<ChatDto> toListDto(List<Chat> chats);
}
