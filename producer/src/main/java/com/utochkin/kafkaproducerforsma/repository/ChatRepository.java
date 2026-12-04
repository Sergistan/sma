package com.utochkin.kafkaproducerforsma.repository;


import com.utochkin.kafkaproducerforsma.models.Chat;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Репозиторий чатов.
 */
@Repository
public interface ChatRepository extends JpaRepository<Chat, Long> {

    // Все чаты сразу с участниками (JOIN FETCH одним запросом):
    // ChatMapper читает users каждого чата — без EntityGraph это N+1.
    @Override
    @EntityGraph(attributePaths = "users")
    List<Chat> findAll();

    // То же для постраничного чтения (getAllChats).
    @Override
    @EntityGraph(attributePaths = "users")
    Page<Chat> findAll(Pageable pageable);

    // Участник ли пользователь с таким именем чата с таким id — одним SQL,
    // без загрузки сущностей. Используется проверкой WebSocket-подписки
    // (SUBSCRIBE /chat/{id}) в ChatSubscriptionInterceptor.
    @Query("select count(c.id) > 0 from Chat c join c.users u " +
            "where c.id = :chatId and u.name = :username")
    boolean isChatMember(@Param("chatId") Long chatId, @Param("username") String username);
}
