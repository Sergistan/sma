package com.utochlin.kafkaconsumerforsma.repositories;

import com.utochlin.kafkaconsumerforsma.models.ProcessedMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Репозиторий маркеров обработанных Kafka-событий (дедупликация).
 */
@Repository
public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessage, String> {
}
