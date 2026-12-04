package com.utochkin.kafkaproducerforsma.repository;


import com.utochkin.kafkaproducerforsma.models.Chat;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
