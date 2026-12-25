package com.utochkin.kafkaproducerforsma.repository;


import com.utochkin.kafkaproducerforsma.models.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Репозиторий постов. */
// Spring Data создаёт реализацию репозитория в рантайме, поэтому в коде
// нет ни одной реализации и ни одного new - IDE считает интерфейс
// неиспользуемым. Отключаем это предупреждение на уровне типа.
@Repository
public interface PostRepository extends JpaRepository<Post, Long> {

    // Лента активности: собственные посты пользователя + посты всех, на кого он
    // подписан, с пагинацией.
    //
    // Запрос на JPQL, а не на сыром SQL: сортировка приходит из Pageable и
    // задаётся ИМЕНЕМ СВОЙСТВА сущности (createdAt). Для нативного запроса
    // пришлось бы писать имя колонки (created_at), и одно неверное слово
    // («createdAt») давало бы ошибку SQL в рантайме. В JPQL имя свойства
    // одно и то же в запросе, в Pageable и в тестах.
    //
    // Подписки берутся через join коллекции followers: f — тот, кто подписан
    // на u, поэтому условие f.id = :userId означает «текущий пользователь
    // подписан на u». Свой по��т пользователя добавляется условием
    // p.user.id = :userId (свой пост виден всегда, даже без подписок).
    //
    // ORDER BY в запросе НЕ задан намеренно: направление сортировки приходит
    // из Pageable (isSortAsDesc контроллера).
    // image_link не выбирается: колонка удалена, ссылка генерируется при выдаче.
    @Query("""
            select p from Post p
            where p.user.id = :userId
               or p.user.id in (select u.id from User u join u.followers f where f.id = :userId)
            """)
    Page<Post> getLastPostsFollowers(@Param("userId") Long userId, Pageable pageable);
}
