package com.utochkin.kafkaproducerforsma.mappers;


import com.utochkin.common.dto.PostDto;
import com.utochkin.kafkaproducerforsma.models.Post;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Маппер постов. createdAt выставляется здесь при создании сущности,
 * authorName при ответе берётся из связанного пользователя.
 */
@Mapper(componentModel = "spring", imports = {
        LocalDateTime.class
})
public interface PostMapper {
    // Сущность -> DTO; имя автора достаётся из post.user.
    @Mapping(target = "authorName", expression = "java(post.getUser().getName())")
    PostDto toDto(Post post);

    // DTO -> сущность; пользователь и картинка назначаются в сервисе.
    @Mapping(target = "createdAt", expression = "java(LocalDateTime.now())")
    @Mapping(target = "user", ignore = true)
    Post toEntity(PostDto postDto);

    List<PostDto> toListDto(List<Post> posts);

}
