package com.utochkin.kafkaconsumerforsma.services.interfaces;

import com.utochkin.common.dto.PostCreatedEvent;

/**
 * Контракт consumer'а: уведомление подписчиков о новом посте автора.
 */
public interface PostService {

    void notifySubscribersAboutPost(Long authorId, PostCreatedEvent event);
}
