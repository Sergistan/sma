package com.utochkin.kafkaproducerforsma.models;

import com.utochkin.common.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Участие пользователя в чате (строка таблицы users_chats).
 * <p>
 * Строка участия не удаляется при выходе из чата — ей ставится статус LEFT.
 * Это и есть механизм, который держит правило «между двумя пользователями
 * существует не более одного чата»: поиск чата пары (ChatRepository
 * .findCommonChat) идёт по всем строкам участия, включая вышедших, поэтому
 * повторное создание чата для той же пары не создаёт второй чат, а
 * возвращает существующий. Вернуться в чат может только тот, кто из него
 * вышел (строка участия со статусом LEFT) — посторонние в чат не попадают.
 */
@Entity
@Table(name = "users_chats")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChatParticipant implements Serializable {

    // Составной ключ (chats_id, user_id) — он же primary key таблицы.
    @EmbeddedId
    private ChatParticipantId id;

    // Чат, в котором пользователь участвует. Значение chats_id берётся из
    // ключа (@MapsId), поэтому в маппинге колонка не дублируется.
    @MapsId("chatId")
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chats_id", nullable = false)
    private Chat chat;

    // Пользователь-участник. Значение user_id берётся из ключа (@MapsId).
    @MapsId("userId")
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    // Статус участия: ACTIVE — в чате, LEFT — вышел, но может вернуться.
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private ParticipantStatus status = ParticipantStatus.ACTIVE;

    // Когда пользователь вышел из чата; null, пока он в чате.
    @Column(name = "left_at")
    private LocalDateTime leftAt;
}
