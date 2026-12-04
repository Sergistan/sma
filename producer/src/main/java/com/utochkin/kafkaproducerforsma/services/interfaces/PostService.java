package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.common.dto.PostDto;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Контракт сервиса постов: CRUD, лента, картинки.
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

    // Лента активности: собственные посты + посты авторов, на которых подписан
    // текущий пользователь.
    List<PostDto> getFeed(Pageable pageable);

    // Все посты (только ADMIN), постранично.
    List<PostDto> getAllPosts(Pageable pageable);
}
