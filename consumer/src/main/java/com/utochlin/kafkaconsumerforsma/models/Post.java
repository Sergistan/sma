package com.utochlin.kafkaconsumerforsma.models;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Пост пользователя (копия модели producer): описание, текст,
 * картинка (имя в хранилище + presigned-ссылка).
 * imageLink — временная ссылка, поэтому хранить её бессрочно нельзя.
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

    // Presigned-ссылка на картинку: генерируется заново при чтении,
    // в БД хранится только как кеш (протухает).
    @Column(name = "image_link", length = 512)
    private String imageLink;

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
