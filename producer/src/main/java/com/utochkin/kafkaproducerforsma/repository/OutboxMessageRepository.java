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
 * <p>
 * Запросы релея — на сыром SQL: отбор батча и «захват» записи должны быть
 * одной короткой транзакцией, а UPDATE'ы работают с колонками, которых
 * нет в сущности как поля.
 */
@Repository
public interface OutboxMessageRepository extends JpaRepository<OutboxMessage, Long> {

    // Неотправленные записи в порядке доставки (по id), которые сейчас не
    // заняты другим релеем. Занятость — это метка claimed_at: запись,
    // взятая в работу, помечается в той же транзакции, что и этот запрос.
    //
    // Протухший захват (claimed_at старше claimTimeoutSeconds) тоже попадает
    // в выборку: это запись, которую релей не успел освободить (процесс
    // упал) — иначе она ждала бы вечно.
    //
    // FOR UPDATE SKIP LOCKED блокирует выбранные строки до конца транзакции
    // (она же ставит claimed_at) и пропускает занятые другим релеем строки
    // вместо ожидания: два инстанса producer'а не берут одну запись дважды.
    // Без этой блокировки между «прочитал» и «пометил claimed_at» было бы
    // окно, в котором запись ещё не занята.
    @Query(value = "select * from outbox_messages where sent_at is null "
            + "and (claimed_at is null or claimed_at < now() - (:claimTimeoutSeconds * interval '1 second')) "
            + "order by id limit :limit for update skip locked", nativeQuery = true)
    List<OutboxMessage> findPendingBatch(@Param("limit") int limit,
                                          @Param("claimTimeoutSeconds") int claimTimeoutSeconds);

    // Захват выбранных записей: метка «в работе» ставится в той же
    // транзакции, что и выбор батча (см. findPendingBatch) — только там
    // строки уже заблокированы, поэтому метку ставит именно тот релей,
    // который их выбрал.
    //
    // С этого момента запись не возьмёт ни один другой релей, даже если
    // этот упадёт — метка протухнет по таймауту и запись вернётся в очередь.
    //
    // Возвращается число помеченных строк: меньше, чем их было, — значит,
    // метку успел поставить кто-то другой (диагностика двойной доставки).
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update outbox_messages set claimed_at = now() where id in (:ids)", nativeQuery = true)
    int claim(@Param("ids") List<Long> ids);

    // Отметка «отправлено»: sent_at и снятие захвата одной командой.
    // Условие sent_at is null делает команду идемпотентной: повторная
    // отметка уже отправленной записи ничего не меняет.
    //
    // Возвращается число обновлённых строк: 0 — запись уже была помечена
    // отправленной (повторная доставка) или удалена уборкой.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update outbox_messages set sent_at = now(), claimed_at = null "
            + "where id = :id and sent_at is null", nativeQuery = true)
    int markSent(@Param("id") Long id);

    // Освобождение захвата после неудачной отправки: запись снова попадёт
    // в батч следующего прохода, а не будет ждать истечения таймаута.
    //
    // Возвращается число обновлённых строк: 0 — освобождать нечего (запись
    // уже отправлена или удалена).
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update outbox_messages set claimed_at = null where id = :id and sent_at is null",
            nativeQuery = true)
    int releaseClaim(@Param("id") Long id);

    // Чистка: отправленные записи старше недели больше не нужны.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from outbox_messages where sent_at < now() - interval '7 days'", nativeQuery = true)
    int deleteSentOlderThanWeek();
}
