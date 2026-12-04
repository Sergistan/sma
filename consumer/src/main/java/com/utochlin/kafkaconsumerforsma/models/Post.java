package com.utochlin.kafkaconsumerforsma.models;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Пост пользователя (копия модели producer): описание, текст, картинка.
 * О картинке хранится только image_name; presigned-ссылка приходит в
 * PostDto из Kafka и в письмах не переживает доставку — так и задумано.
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

    // Заголовок/описание поста.
    @Column(name = "description")
    private String description;

    // Основной текст поста.
    @Column(name = "message")
    private String message;

    // Имя объекта в MinIO — стабильный идентификатор картинки.
    @Column(name = "image_name")
    private String imageName;

    // Дата создания поста.
    @Column(name = "created_at")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    // Автор поста (обратная сторона User.posts).
    @ManyToOne
    @JoinColumn(name = "user_id")
    private User user;
}
