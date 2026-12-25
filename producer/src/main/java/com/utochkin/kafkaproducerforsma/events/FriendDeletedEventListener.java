package com.utochkin.kafkaproducerforsma.events;

import com.utochkin.kafkaproducerforsma.services.interfaces.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Реакция на событие FriendDeletedEvent: удаляет чат бывших друзей.
 * Слушатель — единственное место, где событие дружбы превращается в действие
 * над чатами, поэтому сервисы User и Chat больше не зависят друг от друга.
 */
@Component
@RequiredArgsConstructor
public class FriendDeletedEventListener {

    private final ChatService chatService;

    // Фаза AFTER_COMMIT: сначала фиксируется удаление дружбы в транзакции
    // UserServiceImpl.deleteFriend, и только потом чистится чат —
    // при сбое удаление чата не откатит уже удалённую дружбу.
    // REQUIRES_NEW обязателен: по умолчанию слушатель присоединился бы
    // к уже закоммиченной транзакции, и его DELETE молча потерялся бы —
    // коммита этой транзакции больше не будет.
    // fallbackExecution = true: если события публикуются без активной
    // транзакции, слушатель выполняется немедленно, а не молча теряется.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onFriendDeleted(FriendDeletedEvent event) {
        chatService.deleteChatById(event.chatId());
    }
}
