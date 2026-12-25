package com.utochkin.kafkaproducerforsma.models;

import com.utochkin.common.entity.User;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Пост пользователя: описание, текст, картинка. О картинке хранится только
 * image_name (имя объекта в RustFS) — presigned-ссылка протухает, поэтому
 * генерируется заново при каждой выдаче (см. PostServiceImpl).
 */
@NoArgsConstructor
@AllArgsConstructor
@Setter
@Getter
@Entity
@Builder
@Table(name = "posts")
public class Post implements Serializable {

    // Технический первичный ключ (identity).
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Короткое описание поста.
    @Column(name = "description", nullable = false)
    private String description;

    // Текст поста.
    @Column(name = "message", nullable = false)
    private String message;

    // Стабильное имя объекта в хранилище: UUID + расширение из проверенного
    // Content-Type (клиентский originalFilename не используется).
    @Column(name = "image_name", unique = true)
    private String imageName;

    // Дата и время создания поста.
    @Column(name = "created_at")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    // Автор поста; user_id nullable — FK ON DELETE SET NULL сбрасывает ссылку
    // при удалении пользователя (обратной коллекции User.posts нет: посты
    // читаются запросами репозиториев).
    @ManyToOne
    @JoinColumn(name = "user_id")
    private User user;
}
