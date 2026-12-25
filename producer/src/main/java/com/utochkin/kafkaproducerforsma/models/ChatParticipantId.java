package com.utochkin.kafkaproducerforsma.models;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Составной ключ участия в чате: пара «чат + пользователь».
 * Это тот же ключ, что и у join-таблицы users_chats (primary key
 * (chats_id, user_id)), поэтому одна связь «пользователь — чат» не может
 * появиться дважды: повторный вход в чат обновляет существующую строку,
 * а не создаёт новую.
 */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class ChatParticipantId {

    // Идентификатор чата.
    @Column(name = "chats_id")
    private Long chatId;

    // Идентификатор пользователя.
    @Column(name = "user_id")
    private Long userId;
}
