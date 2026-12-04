package com.utochkin.kafkaproducerforsma.repository;


import com.utochkin.kafkaproducerforsma.models.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

/** Репозиторий постов. */
@Repository
public interface PostRepository extends JpaRepository<Post, Long> {

    // Лента активности: собственные посты пользователя + посты всех, на кого он
    // подписан, с пагинацией. LEFT JOIN не отсекает посты пользователя без
    // подписок, поэтому фильтр стоит в WHERE (автор — сам пользователь или
    // найдена его подписка на автора).
    // ORDER BY в запросе НЕ задан намеренно: направление сортировки приходит
    // из Pageable (isSortAsDesc контроллера). Статический ORDER BY в @Query
    // не замещает, а ДОПОЛНЯЕТ сортировку Pageable — первым срабатывал бы он,
    // и лента всегда шла бы по убыванию.
    // image_link не выбирается: колонка удалена, ссылка генерируется при выдаче.
    @Query(value = "SELECT p.id, p.description, p.message, p.image_name, p.created_at, p.user_id FROM posts p LEFT JOIN followers f ON f.user_id = p.user_id AND f.follower_id = ?1 WHERE p.user_id = ?1 OR f.follower_id IS NOT NULL", nativeQuery = true)
    Page<Post> getLastPostsFollowers(Long userId, Pageable pageable);
}
