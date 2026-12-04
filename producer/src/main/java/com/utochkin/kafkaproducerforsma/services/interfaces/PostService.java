package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.common.dto.PostDto;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Контракт сервиса постов: CRUD, лента подписок, картинки.
 */
public interface PostService {

    // Создание поста; file опционален — картинка уходит в объектное хранилище.
    PostDto createPost(PostDto postDto, MultipartFile file);

    // Получение поста по id (результат кэшируется).
    PostDto getPost(Long postId);

    // Изменение поста; заменяет картинку, старая удаляется из хранилища.
    PostDto updatePost(Long postId, PostDto postDto, MultipartFile file);

    // Удаление поста вместе с его картинкой.
    Long deletePost(Long postId);

    // Лента активности: посты пользователей, на которых подписан текущий.
    List<PostDto> getFeedUser(Pageable paging);

    // Все посты (только ADMIN), постранично.
    List<PostDto> getAllPosts(Pageable pageable);
}
