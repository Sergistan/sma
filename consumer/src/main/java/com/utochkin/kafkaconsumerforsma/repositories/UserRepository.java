package com.utochkin.kafkaconsumerforsma.repositories;

import com.utochkin.kafkaconsumerforsma.models.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Репозиторий пользователей: consumer только читает пользователей,
 * изменениями занимается producer.
 */
@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    // Email'ы подписчиков автора одним запросом-проекцией: без загрузки
    // сущностей User и ленивой инициализации коллекции followers.
    // Пустой список — автора нет или подписчиков нет.
    @Query("select f.email from User u join u.followers f where u.id = :userId")
    List<String> findFollowerEmails(@Param("userId") Long userId);
}
