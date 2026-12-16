package com.utochkin.kafkaconsumerforsma.repositories;

import com.utochkin.kafkaconsumerforsma.models.ProcessedMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Репозиторий маркеров обработанных Kafka-событий (дедупликация).
 */
@Repository
public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessage, String> {

    // Атомарная пометка «событие обработано». Почему не saveAndFlush +
    // catch DataIntegrityViolationException: у маркера назначенный (не
    // генерируемый) PK, поэтому Spring Data вызывает merge() — для
    // существующего eventId он молча сделает SELECT + UPDATE, исключение
    // не бросится, и дубль уйдёт в повторную рассылку. INSERT ... ON CONFLICT
    // DO NOTHING честно возвращает 1 (событие новое) или 0 (повтор) без
    // исключений и без порчи транзакции — корректно и для последовательных,
    // и для параллельных дублей.
    @Modifying
    @Query(value = "insert into processed_messages (event_id, processed_at) values (:eventId, now()) on conflict do nothing",
            nativeQuery = true)
    int insertIgnore(@Param("eventId") String eventId);
}
