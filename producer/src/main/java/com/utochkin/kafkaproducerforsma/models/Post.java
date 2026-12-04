package com.utochkin.kafkaproducerforsma.models;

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

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "description")
    private String description;

    @Column(name = "message")
    private String message;

    // Стабильное имя объекта в хранилище (UUID + исходное имя файла).
    @Column(name = "image_name")
    private String imageName;

    @Column(name = "created_at")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    @ManyToOne
    @JoinColumn(name = "user_id")
    private User user;
}
