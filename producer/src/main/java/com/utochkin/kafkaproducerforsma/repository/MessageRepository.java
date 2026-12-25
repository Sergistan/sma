package com.utochkin.kafkaproducerforsma.repository;


import com.utochkin.kafkaproducerforsma.models.Message;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Репозиторий сообщений чатов. */
// Spring Data создаёт реализацию репозитория в рантайме, поэтому в коде
// нет ни одной реализации и ни одного new - IDE считает интерфейс
// неиспользуемым. Отключаем это предупреждение на уровне типа.
@Repository
public interface MessageRepository extends JpaRepository<Message, Long> {

    // Последнее сообщение чата (null, если сообщений ещё нет).
    @Query(value = "SELECT f.text FROM messages f WHERE f.chat_id = ?1 ORDER BY f.id DESC LIMIT 1", nativeQuery = true)
    String getLastMessageFromChat(Long chatId);

    // История сообщений чата постранично. countQuery задан явно: без него
    // Spring Data выводит count из основного запроса, вырезая fetch, но
    // оставляя ненужный для подсчёта join к users (ToOne-join не меняет
    // число строк) — наш count обходится одной таблицей. Вдобавок вывод
    // count для fetch-join не гарантирован контрактом и в старых версиях
    // Spring Data падал. sender подтягивается сразу fetch-join'ом — без
    // follow-up-запросов на каждого отправителя. ORDER BY обязателен:
    // без него страницы LIMIT/OFFSET не детерминированы.
    @Query(value = """
            select m from Message m
            join fetch m.sender
            where m.chat.id = :chatId
            order by m.id
            """,
            countQuery = "select count(m) from Message m where m.chat.id = :chatId")
    Page<Message> getMessagesInChat(@Param("chatId") Long chatId, Pageable pageable);
}
