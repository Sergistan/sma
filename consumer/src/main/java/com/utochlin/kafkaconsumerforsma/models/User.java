package com.utochlin.kafkaconsumerforsma.models;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Пользователь (копия модели producer для локальной БД consumer'а).
 * Связи: друзья/подписчики/заявки в друзья (ManyToMany через таблицы
 * friends/followers/friend_requests) и чаты.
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
    @Column(name = "name")
    private String name;

    // BCrypt-хеш пароля: открытый пароль в БД не хранится.
    @Column(name = "password")
    private String password;

    @Column(name = "email")
    private String email;

    // Роль для авторизации; хранится строкой, чтобы enum можно было переименовать.
    @Enumerated(value = EnumType.STRING)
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

    // Чаты пользователя (обратная сторона связи Chat.users).
    @ManyToMany
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<Chat> chats;

    // Отправленные сообщения (обратная сторона связи Message.sender).
    @OneToMany(mappedBy = "sender", cascade = CascadeType.ALL)
    private List<Message> messages;

}
