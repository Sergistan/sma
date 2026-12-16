package com.utochkin.kafkaconsumerforsma.models;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Чат между двумя пользователями (копия модели producer):
 * история сообщений обратной коллекцией не держится — синхронно с producer.
 *
 * Состав чата (строки участия со статусом ACTIVE/LEFT) ведёт producer:
 * consumer читает чаты, но не участвует в диалоге и не управляет
 * участниками, поэтому коллекция участников здесь не заводится.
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
    // nullable: чат без сообщений существует (NOT NULL снят миграцией).
    @Column(name = "last_message", length = 255)
    private String lastMessage;

}
