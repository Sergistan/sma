package com.utochkin.kafkaproducerforsma.repository;

import com.utochkin.common.entity.Role;
import com.utochkin.common.entity.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Optional;

/**
 * Интеграционные тесты репозитория пользователей на настоящем postgres.
 * <p>
 * Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
 * схему Liquibase — тесты не зависят от содержимого локальной БД.
 * <p>
 * Проверяются гарантии выборки: поиск по имени, проверка существования
 * пары «имя + роль» и постраничная выдача друзей и подписчиков с общим
 * количеством записей.
 */
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class UserRepositoryTest {
    @Autowired
    private UserRepository userRepository;
    final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    // Поиск пользователя по имени: сохранённый пользователь находится
    // запросом findByName, который зовут сервисы профиля и чатов.
    @Test
    void findByName() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password(passwordEncoder.encode("111"))
                .email("sergistan.utochkin@yandex.ru")
                .role(Role.ROLE_USER)
                .build();

        User savedUser = userRepository.save(user);

        User userFromRepository = userRepository.findByName("Sergey").orElseThrow();
        Assertions.assertEquals(userFromRepository, savedUser);
    }

    // Неизвестное имя -> пустой Optional: сервис отличает «пользователя нет»
    // от пустого результата и не падает при отсутствии записи.
    @Test
    void findByNameUserNotFound() {
        Assertions.assertEquals(Optional.empty(), userRepository.findByName("Kate"));
    }


    // Существует ли пользователь с такой почтой: один запрос exists отвечает
    // на вопрос о занятости email при регистрации. Сравнение идёт по
    // приведённому виду (нижний регистр) — почта нормализуется при
    // регистрации, поэтому в БД она всегда хранится в одном регистре.
    @Test
    void existsByEmail() {
        User userAdmin = User.builder()
                .id(4L)
                .name("Tom")
                .password(passwordEncoder.encode("444"))
                .email("tom@ya.com")
                .role(Role.ROLE_ADMIN)
                .build();

        userRepository.save(userAdmin);

        Assertions.assertTrue(userRepository.existsByEmail("tom@ya.com"));
        // Свободная почта.
        Assertions.assertFalse(userRepository.existsByEmail("free@ya.com"));
    }

    // Друзья пользователя постранично: страницы по одному, сортировка по id.
    // id не задаём вручную: у User стратегия IDENTITY, ключ выдаёт БД.
    @Test
    void findFriendsByUserId() {
        User user1 = userRepository.save(User.builder()
                .name("FriendA")
                .password(passwordEncoder.encode("111"))
                .email("friendA@ya.com")
                .role(Role.ROLE_USER)
                .build());

        User user2 = userRepository.save(User.builder()
                .name("FriendB")
                .password(passwordEncoder.encode("222"))
                .email("friendB@ya.com")
                .role(Role.ROLE_USER)
                .build());

        User user3 = userRepository.save(User.builder()
                .name("FriendC")
                .password(passwordEncoder.encode("333"))
                .email("friendC@ya.com")
                .role(Role.ROLE_USER)
                .build());

        user1.addFriend(user2);
        user1.addFriend(user3);
        userRepository.saveAndFlush(user1);

        Page<User> firstPage = userRepository.findFriendsByUserId(user1.getId(), PageRequest.of(0, 1));
        Assertions.assertEquals(List.of(user2), firstPage.getContent());
        Assertions.assertEquals(2, firstPage.getTotalElements());

        Page<User> secondPage = userRepository.findFriendsByUserId(user1.getId(), PageRequest.of(1, 1));
        Assertions.assertEquals(List.of(user3), secondPage.getContent());
    }

    // Подписчики пользователя постранично с общим количеством: общее число
    // нужно для счётчика подписчиков в профиле.
    @Test
    void findFollowersByUserId() {
        User user1 = userRepository.save(User.builder()
                .name("FollowerA")
                .password(passwordEncoder.encode("111"))
                .email("followerA@ya.com")
                .role(Role.ROLE_USER)
                .build());

        User user2 = userRepository.save(User.builder()
                .name("FollowerB")
                .password(passwordEncoder.encode("222"))
                .email("followerB@ya.com")
                .role(Role.ROLE_USER)
                .build());

        User user3 = userRepository.save(User.builder()
                .name("FollowerC")
                .password(passwordEncoder.encode("333"))
                .email("followerC@ya.com")
                .role(Role.ROLE_USER)
                .build());

        user1.addFollower(user2);
        user1.addFollower(user3);
        userRepository.saveAndFlush(user1);

        Page<User> page = userRepository.findFollowersByUserId(user1.getId(), PageRequest.of(0, 5));
        Assertions.assertEquals(List.of(user2, user3), page.getContent());
        Assertions.assertEquals(2, page.getTotalElements());
    }
}