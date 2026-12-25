package com.utochkin.kafkaproducerforsma.repository;

import com.utochkin.kafkaproducerforsma.models.OutboxMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Репозиторий outbox-записей.
 */
@Repository
public interface OutboxMessageRepository extends JpaRepository<OutboxMessage, Long> {

    // Пачка неотправленных записей с блокировкой строк: FOR UPDATE SKIP LOCKED
    // позволяет нескольким инстансам producer'а работать параллельно, не
    // схлопываясь за одни и те же строки (занятые пропускаются).
    @Query(value = "select * from outbox_messages where sent_at is null order by id limit :limit for update skip locked", nativeQuery = true)
    List<OutboxMessage> lockPendingBatch(@Param("limit") int limit);

    // Чистка: отправленные записи старше недели больше не нужны.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from outbox_messages where sent_at < now() - interval '7 days'", nativeQuery = true)
    int deleteSentOlderThanWeek();
}
