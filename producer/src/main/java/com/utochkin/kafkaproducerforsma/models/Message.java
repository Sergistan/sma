package com.utochkin.kafkaproducerforsma.models;

import com.utochkin.common.entity.User;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Сообщение чата: текст, время отправки, отправитель и чат (ManyToOne).
 * Содержательные поля помечены @JsonIgnore, чтобы сущность не утекала в JSON.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode
@Builder
@Table(name = "messages")
public class Message implements Serializable {

    // Технический первичный ключ (identity).
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false , updatable = false)
    private Long id;

    // Текст сообщения.
    @Column(name = "text", nullable = false)
    private String text;

    // Время отправки (не меняется после создания).
    @Column(name = "sent_at")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime sentAt;

    // Кто отправил сообщение (обратной коллекции в User нет: сообщения
    // читаются запросами репозиториев).
    // Отправитель и чат — ленивые связи (@ManyToOne). В JSON сущность не
    // отдаётся наружу (API работает с DTO), но @JsonIgnore страхует от
    // случайной сериализации самой сущности.
    @ManyToOne
    @JsonIgnore
    @JoinColumn (name = "sender_id")
    private User sender;

    // Чат, в котором отправлено сообщение (обратной коллекции в Chat нет:
    // сообщения читаются запросами репозиториев).
    @ManyToOne
    @JoinColumn (name = "chat_id")
    private Chat chat;
}
