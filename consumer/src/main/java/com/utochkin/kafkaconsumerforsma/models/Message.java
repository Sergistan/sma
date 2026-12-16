package com.utochkin.kafkaconsumerforsma.models;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Сообщение чата (копия модели producer): текст, время отправки,
 * отправитель и чат (ManyToOne). Содержательные поля помечены
 * @JsonIgnore, чтобы сущность не утекала в JSON.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode
@Table(name = "messages")
public class Message implements Serializable {

    // Технический первичный ключ (identity).
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false , updatable = false)
    private Long id;

    // Текст сообщения.
    @Column(name = "text", nullable = false, length = 255)
    private String text;

    // Время отправки (не меняется после создания).
    @Column(name = "sent_at")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime sentAt;

    // Кто отправил сообщение (обратная сторона User.messages).
    @ManyToOne
    @JoinColumn (name = "sender_id")
    @JsonIgnore
    private User sender;

    // Чат, в котором отправлено сообщение (обратная сторона Chat.messages).
    @ManyToOne
    @JoinColumn (name = "chat_id")
    @JsonIgnore
    private Chat chat;

}
