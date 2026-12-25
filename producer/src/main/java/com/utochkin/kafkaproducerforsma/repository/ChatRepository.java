package com.utochkin.kafkaproducerforsma.repository;


import com.utochkin.kafkaproducerforsma.models.Chat;
import com.utochkin.kafkaproducerforsma.models.ParticipantStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Репозиторий чатов.
 */
@Repository
public interface ChatRepository extends JpaRepository<Chat, Long> {

    // Все чаты постранично, сразу с участниками (JOIN FETCH одним запросом):
    // ChatMapper читает участников каждого чата — без EntityGraph это N+1.
    @Override
    @NonNull
    @EntityGraph(attributePaths = "participants.user")
    Page<Chat> findAll(@NonNull Pageable pageable);

    // Участвует ли пользователь username в чате chatId с указанным
    // статусом — одним SQL-запросом (count > 0), без загрузки сущностей
    // Chat и ChatParticipant. Статус задаётся параметром: ACCESS считает
    // только участников со статусом ACTIVE (вышедший из чата доступа
    // к переписке не имеет), EXISTS — и вышедших тоже (по ним находится
    // чат пары). Места использования:
    // 1) ChatServiceImpl.checkMembership — проверка доступа к чтению чата
    //    (последнее сообщение, история сообщений);
    // 2) ChatSubscriptionInterceptor — право на WebSocket-подписку
    //    SUBSCRIBE /chat/{id} (через ChatService.isChatMember).
    @Query("select count(c.id) > 0 from Chat c join c.participants p "
            + "where c.id = :chatId and p.user.name = :username and p.status = :status")
    boolean isParticipant(@Param("chatId") Long chatId,
                          @Param("username") String username,
                          @Param("status") ParticipantStatus status);

    // Единственный общий чат пары: по бизнес-правилу (createChat) чат между
    // двумя пользователями максимум один, поэтому ответ — Optional, а не
    // список. Используется созданием чата и удалением чата при удалении
    // друга и отписке от друга (deleteFriend/unfollowUser). Два INNER JOIN
    // к users_chats оставляют только чаты, где есть обе строки (first, second).
    //
    // Статус участия в запросе НЕ проверяется: строка участия выбывшего
    // пользователя не удаляется, а помечается LEFT, поэтому чат пары
    // находится всегда, пока чат жив. Именно это и держит правило
    // «один чат между двумя уникальными пользователями»: повторное создание
    // чата для той же пары находит существующий чат вместо того, чтобы
    // создать второй.
    @Query("""
            select distinct c from Chat c
            join c.participants firstMember
            join c.participants secondMember
            where firstMember.user.id = :firstUserId and secondMember.user.id = :secondUserId
            """)
    Optional<Chat> findCommonChat(@Param("firstUserId") Long firstUserId, @Param("secondUserId") Long secondUserId);

    // Чат по id с блокировкой строки (SELECT FOR UPDATE): сериализует
    // параллельные операции, меняющие состав участников, — двое
    // одновременно не «вступят» в чат с одним свободным местом (joinChat),
    // а одновременный выход обоих участников не оставит пустой чат
    // (leaveChat).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Chat c where c.id = :chatId")
    Optional<Chat> findChatByIdForUpdate(@Param("chatId") Long chatId);

    // Чаты пользователя: и активные, и те, из которых он вышел (строка
    // участия остаётся, поэтому по ней чат находится всегда). Фильтр — по
    // строке участия в users_chats, без фильтра по статусу: вышедший видит
    // свой чат в списке и может в него вернуться.
    // Подзапрос вместо JOIN: так EntityGraph ниже не дублирует join
    // коллекции участников и не ломает постраничную выборку.
    @Query("select c from Chat c where c.id in "
            + "(select p.chat.id from ChatParticipant p where p.user.id = :userId)")
    @EntityGraph(attributePaths = "participants.user")
    Page<Chat> findChatsOfUser(@Param("userId") Long userId, Pageable pageable);
}
