package com.utochkin.kafkaproducerforsma.repository;


import com.utochkin.common.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** Репозиторий пользователей. */
@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    // Поиск по уникальному имени пользователя.
    Optional<User> findByName(String name);

    // Существует ли пользователь с такой почтой — проверка уникальности
    // email при регистрации одним SQL-запросом, без загрузки сущностей.
    // Нужна, потому что users.email в БД объявлен UNIQUE: без проверки
    // повторная регистрация с той же почтой роняла бы транзакцию
    // (DataIntegrityViolationException -> 500 вместо 400).
    boolean existsByEmail(String email);

    // Друзья пользователя постранично одним запросом через join к friends:
    // LIMIT/OFFSET и count считаются в БД, а не в памяти Java (пейджинг по
    // коллекции User.friends грузил бы её целиком). ORDER BY обязателен —
    // без него страницы LIMIT/OFFSET не детерминированы.
    @Query("""
            select friend from User u
            join u.friends friend
            where u.id = :userId
            order by friend.id
            """)
    Page<User> findFriendsByUserId(@Param("userId") Long userId, Pageable pageable);

    // Подписчики пользователя постранично — аналогично друзьям.
    @Query("""
            select follower from User u
            join u.followers follower
            where u.id = :userId
            order by follower.id
            """)
    Page<User> findFollowersByUserId(@Param("userId") Long userId, Pageable pageable);

    // Пользователь по id с блокировкой строки (SELECT FOR UPDATE). Единый
    // порядок (по возрастанию id) исключает взаимоблокировки. Используется
    // мутациями состояния дружбы (заявка, принятие, отклонение, удаление
    // друга, отписка) и созданием/вступлением в чат: параллельные операции
    // одной пары пользователей сериализуются, и вторая видит уже изменённое
    // состояние вместо потери обновлений.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :userId")
    Optional<User> findByIdForUpdate(@Param("userId") Long userId);
}
