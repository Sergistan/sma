package com.utochlin.kafkaconsumerforsma.models;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Чат между двумя пользователями (копия модели producer):
 * связь ManyToMany через users_chats и история сообщений;
 * lastMessage — текст последнего сообщения.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "chats")
public class Chat implements Serializable {

    // Технический первичный ключ (identity).
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Дата создания чата (для сортировки и отображения).
    @Column(name = "created_at")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime createdAt;

    // Денормализация: текст последнего сообщения, чтобы не ходить
    // в таблицу messages за каждым отображением списка чатов.
    @Column(name = "last_message")
    private String lastMessage;

    // Участники чата (максимум двое) через таблицу users_chats.
    @ManyToMany
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @JoinTable(
            name = "users_chats",
            joinColumns = @JoinColumn(name = "chats_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id")
    )
    private Set<User> users;

    // История сообщений чата (обратная сторона связи Message.chat).
    @OneToMany(cascade = CascadeType.ALL , mappedBy = "chat")
    private List<Message> messages;


}
