package com.utochkin.common.entity;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.util.HashSet;
import java.util.Set;

/**
 * Пользователь. Хранит только связи, по которым ходит бизнес-логика:
 * друзья/подписчики/заявки в друзья (ManyToMany через таблицы
 * friends/followers/friend_requests). Обратные навигационные коллекции
 * (posts/messages/chats) не заведены: посты и сообщения читаются запросами
 * репозиториев, общие чаты — через ChatRepository.findCommonChat.
 * Вспомогательные методы поддерживают стороны связей в согласованном виде.
 * <p>
 * Сущность живёт в общем модуле, потому что таблица users общая для обоих
 * приложений: producer её меняет, consumer только читает (email'ы
 * подписчиков автора). Одна копия сущности — одна правда о мэппинге
 * колонок: раньше у приложений были свои копии, и они могли разойтись
 * (у consumer'а, например, была длина role = 256, а у producer'а —
 * значение по умолчанию).
 */
@NoArgsConstructor
@AllArgsConstructor
@Setter
@Getter
@Entity
@Builder
@Table(name = "users")
public class User implements Serializable {

    // Технический первичный ключ (identity).
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Уникальное имя для логина.
    @Column(name = "name", nullable = false, unique = true)
    private String name;

    // BCrypt-хеш пароля: открытый пароль в БД не хранится.
    @Column(name = "password", nullable = false)
    private String password;

    // Электронная почта пользователя.
    @Column(name = "email", nullable = false, unique = true)
    private String email;

    // Роль для авторизации; хранится строкой, чтобы enum можно было переименовать.
    // Длина 256 — как в users.role (создано миграцией users.sql).
    @Enumerated(value = EnumType.STRING)
    @Column(name = "role", nullable = false, length = 256)
    private Role role;

    // Друзья — симметричная связь ManyToMany через таблицу friends.
    @Builder.Default
    @ManyToMany
    @JoinTable(name = "friends",
            joinColumns = @JoinColumn(name = "user_id", referencedColumnName = "id"),
            inverseJoinColumns = @JoinColumn(name = "friend_id", referencedColumnName = "id"))
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<User> friends = new HashSet<>();

    // Подписчики (отправители принятых/отклонённых заявок): односторонняя
    // связь через followers.
    @Builder.Default
    @ManyToMany
    @JoinTable(name = "followers",
            joinColumns = @JoinColumn(name = "user_id", referencedColumnName = "id"),
            inverseJoinColumns = @JoinColumn(name = "follower_id", referencedColumnName = "id"))
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<User> followers = new HashSet<>();

    // Входящие заявки в друзья, ждущие решения.
    @Builder.Default
    @ManyToMany
    @JoinTable(name = "friend_requests",
            joinColumns = @JoinColumn(name = "user_id", referencedColumnName = "id"),
            inverseJoinColumns = @JoinColumn(name = "friend_request_id", referencedColumnName = "id"))
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<User> friendRequests = new HashSet<>();

    // Дружба симметрична: связь добавляется у обеих сторон.
    public void addFriend(User user) {
        this.friends.add(user);
        user.getFriends().add(this);
    }

    // Разрыв дружбы — удаляем связь у обеих сторон. Одновременно this
    // отписывается от user: подписка снимается тем же способом, которым была
    // создана, поэтому любой разрыв дружбы ведёт к одному состоянию в БД.
    public void deleteFriend(User user) {
        this.friends.remove(user);
        user.getFriends().remove(this);
        user.deleteFollower(this);
    }

    // Подписка односторонняя: user становится подписчиком this.
    public void addFollower(User user) {
        this.followers.add(user);
    }

    // Пользователь user перестаёт быть подписчиком this.
    public void deleteFollower(User user) {
        this.followers.remove(user);
    }

    // Входящая заявка в друзья от user — ждёт решения this.
    public void addFriendRequest(User user) {
        this.friendRequests.add(user);
    }

    // Заявка от user снята (принята или отклонена).
    public void deleteFriendRequest(User user) {
        this.friendRequests.remove(user);
    }
}
