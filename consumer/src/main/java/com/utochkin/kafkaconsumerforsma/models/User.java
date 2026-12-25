package com.utochkin.kafkaconsumerforsma.models;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.util.HashSet;
import java.util.Set;

/**
 * Пользователь (копия модели producer для локальной БД consumer'а).
 * Хранит только связи, по которым ходит логика рассылок:
 * друзья/подписчики/заявки в друзья (ManyToMany через таблицы
 * friends/followers/friend_requests). Обратные навигационные коллекции
 * (posts/messages/chats) не заведены — синхронно с producer.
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
    @Column(name = "name", nullable = false, unique = true, length = 255)
    private String name;

    // BCrypt-хеш пароля: открытый пароль в БД не хранится.
    @Column(name = "password", nullable = false, length = 255)
    private String password;

    // Электронная почта пользователя: именно на неё уходят уведомления о постах.
    @Column(name = "email", nullable = false, unique = true, length = 255)
    private String email;

    // Роль для авторизации; хранится строкой, чтобы enum можно было переименовать.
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

}
