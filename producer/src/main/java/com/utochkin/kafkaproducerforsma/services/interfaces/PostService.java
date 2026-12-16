package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.request.PostRequest;
import com.utochkin.kafkaproducerforsma.dto.response.PostResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Контракт сервиса постов: CRUD, лента, картинки.
 */
public interface PostService {

    // Создание поста; file опционален — картинка уходит в объектное хранилище.
    PostResponse createPost(PostRequest request, MultipartFile file);

    // Получение поста по id (результат кэшируется).
    PostResponse getPost(Long postId);

    // Изменение поста; заменяет картинку, старая удаляется из хранилища.
    PostResponse updatePost(Long postId, PostRequest request, MultipartFile file);

    // Удаление поста вместе с его картинкой.
    Long deletePost(Long postId);

    // Лента активности: собственные посты + посты авторов, на которых подписан
    // текущий пользователь.
    List<PostResponse> getFeed(Pageable pageable);

    // Все посты (только ADMIN), постранично.
    List<PostResponse> getAllPosts(Pageable pageable);
}
