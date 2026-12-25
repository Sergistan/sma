package com.utochkin.kafkaconsumerforsma.services.interfaces;

import com.utochkin.common.dto.PostCreatedEvent;

/**
 * Контракт consumer'а: уведомление подписчиков о новом посте автора.
 */
public interface PostService {

    // Уведомление подписчиков автора о новом посте: id автора и само событие.
    void notifySubscribersAboutPost(Long authorId, PostCreatedEvent event);
}
