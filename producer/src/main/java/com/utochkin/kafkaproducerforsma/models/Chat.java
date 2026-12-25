package com.utochkin.kafkaproducerforsma.models;

import com.utochkin.common.entity.User;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Чат между двумя пользователями. Участники хранятся строками участия
 * (ChatParticipant, таблица users_chats): у каждой строки есть статус
 * (ACTIVE/LEFT), поэтому уход пользователя из чата не удаляет связь, а
 * помечает её — и чат пары остаётся тем же самым чатом.
 * История сообщений не держится обратной коллекцией: она читается запросами
 * MessageRepository; lastMessage — денормализация текста последнего сообщения.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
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
    // Строки участия удаляются каскадом вместе с чатом, а выход из чата
    // помечает строку статусом LEFT, а не удаляет её.
    // @Builder.Default, чтобы Chat.builder().build() давал пустую
    // коллекцию, а не null (как у User и Post).
    @Builder.Default
    @OneToMany(mappedBy = "chat", cascade = CascadeType.ALL, orphanRemoval = true)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<ChatParticipant> participants = new HashSet<>();

    // Идентификаторы участников, которые сейчас в чате (вышедшие не входят), по
    // возрастанию. Это то, что показывается в ответе чата: вышедший
    // пользователь теряет доступ к чату, но остаётся его участником.
    public List<Long> getActiveMemberIds() {
        return participants.stream()
                .filter(participant -> participant.getStatus() == ParticipantStatus.ACTIVE)
                .map(participant -> participant.getUser().getId())
                .sorted()
                .toList();
    }

    // Строка участия пользователя в чате: пользователь в чате (ACTIVE).
    public void addParticipant(User user) {
        addParticipant(user, ParticipantStatus.ACTIVE);
    }

    // Строка участия пользователя в чате с заданным статусом: ACTIVE —
    // пользователь в чате, LEFT — вышел, но сохраняет право вернуться.
    // Строка не удаляется при выходе: по ней находится чат пары.
    public void addParticipant(User user, ParticipantStatus status) {
        participants.add(ChatParticipant.builder()
                .id(new ChatParticipantId(id, user.getId()))
                .chat(this)
                .user(user)
                .status(status)
                .build());
    }

    // Статус участия пользователя в чате; null, если он не участник.
    public ParticipantStatus statusOf(Long userId) {
        return participants.stream()
                .filter(participant -> participant.getUser().getId().equals(userId))
                .map(ChatParticipant::getStatus)
                .findFirst()
                .orElse(null);
    }
}
