package com.utochkin.kafkaproducerforsma.repository;


import com.utochkin.kafkaproducerforsma.models.Message;
import com.utochkin.kafkaproducerforsma.models.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Репозиторий сообщений чатов. */
@Repository
public interface MessageRepository extends JpaRepository<Message, Long> {

    // Последнее сообщение чата (null, если сообщений ещё нет).
    @Query(value = "SELECT f.text FROM messages f WHERE f.chat_id = ?1 ORDER BY f.id DESC LIMIT 1", nativeQuery = true)
    String getLastMessageFromChat(Long chatId);

    // Вся история сообщений чата в порядке отправки.
    @Query(value = "SELECT * FROM messages f WHERE f.chat_id = ?1 ORDER BY f.id", nativeQuery = true)
    List<Message> getAllMessagesInChat(Long chatId);
}
