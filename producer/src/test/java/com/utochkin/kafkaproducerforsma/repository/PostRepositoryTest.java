package com.utochkin.kafkaproducerforsma.repository;

import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.common.entity.Role;
import com.utochkin.common.entity.User;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;

/**
 * Интеграционные тесты репозитория постов на настоящем postgres.
 * <p>
 * Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
 * схему Liquibase — тесты не зависят от содержимого локальной БД.
 * Идентификаторы не задаются вручную: IDENTITY присваивает их сразу при
 * persist, поэтому связанные сущности видны друг другу без ухищрений с merge.
 * <p>
 * Проверяется главная гарантия ленты: посты пользователя и посты его
 * подписок отдаются постранично в заданном порядке (ASC/DESC по created_at),
 * а общее количество элементов не зависит от размера страницы.
 */
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PostRepositoryTest {
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PostRepository postRepository;
    final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private User user1;
    private Post savePost0;
    private Post savePost1;
    private Post savePost2;

    // Подготовка данных: три пользователя (автор поста и два подписчика) и
    // три поста с разным временем создания — лента должна их перемежать.
    @BeforeEach
    void setUp() {
        // Имена и почта уникальны: в БД уже есть сиды Liquibase (Sergey, Ilya...).
        user1 = User.builder()
                .name("SergeyRepo")
                .password(passwordEncoder.encode("111"))
                .email("sergey.repo@test.local")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .build();

        // Локальные переменные: эти пользователи и посты нужны только
        // внутри подготовки данных — наружу отдаются сохранённые посты.
        User user2 = User.builder()
                .name("IlyaRepo")
                .password(passwordEncoder.encode("222"))
                .email("ilya.repo@test.local")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .build();

        User user3 = User.builder()
                .name("AlinaRepo")
                .password(passwordEncoder.encode("333"))
                .email("alina.repo@test.local")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .build();

        // Собственный пост user1: лента включает посты самого пользователя
        // вместе с постами его подписок.
        Post post0 = Post.builder()
                .createdAt(LocalDateTime.now().plusSeconds(15))
                .description("Description 0")
                .message("Message 0")
                .imageName("UUID + Date + picture0.jpg")
                .user(user1)
                .build();

        Post post1 = Post.builder()
                .createdAt(LocalDateTime.now())
                .description("Description 1")
                .message("Message 1")
                .imageName("UUID + Date + picture1.jpg")
                .user(user2)
                .build();

        Post post2 = Post.builder()
                .createdAt(LocalDateTime.now().plusSeconds(30))
                .description("Description 1")
                .message("Message 2")
                .imageName("UUID + Date + picture2.jpg")
                .user(user3)
                .build();

        user2.addFollower(user1);
        user3.addFollower(user1);

        // Сначала пользователи (с ними FK постов и подписок), затем посты.
        userRepository.save(user1);
        userRepository.save(user2);
        userRepository.save(user3);
        savePost0 = postRepository.save(post0);
        savePost1 = postRepository.save(post1);
        savePost2 = postRepository.save(post2);
    }

    // Лента по возрастанию времени создания: собственный пост user1
    // перемежается с постами подписок по времени создания.
    @Test
    void getLastPostsFollowersASC() {
        Pageable paging = PageRequest.of(0, 3, Sort.by("createdAt"));

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user1.getId(), paging);
        List<Post> content = lastPostsFollowers.getContent();

        Assertions.assertEquals(3, lastPostsFollowers.getTotalElements());
        Assertions.assertEquals(content.get(0), savePost1);
        Assertions.assertEquals(content.get(1), savePost0);
        Assertions.assertEquals(content.get(2), savePost2);
    }


    // Лента по убыванию времени создания: свежие посты идут первыми, как того
    // ждёт клиент.
    @Test
    void getLastPostsFollowersDESC() {
        Pageable paging = PageRequest.of(0, 3, Sort.by("createdAt").descending());

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user1.getId(), paging);
        List<Post> content = lastPostsFollowers.getContent();

        Assertions.assertEquals(3, lastPostsFollowers.getTotalElements());
        Assertions.assertEquals(content.get(0), savePost2);
        Assertions.assertEquals(content.get(1), savePost0);
        Assertions.assertEquals(content.get(2), savePost1);
    }

    // Вторая страница пуста, но totalElements сохраняется: счётчик постов в
    // профиле не должен зависеть от размера страницы.
    @Test
    void getLastPostsFollowersPageWhereThereAreNoPosts() {
        Pageable paging = PageRequest.of(2, 2, Sort.by("createdAt"));

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user1.getId(), paging);
        List<Post> content = lastPostsFollowers.getContent();

        Assertions.assertEquals(3, lastPostsFollowers.getTotalElements());
        Assertions.assertThrows(IndexOutOfBoundsException.class, () -> content.get(0));
    }

    // Пагинация: страница размером 1 содержит только первый пост.
    @Test
    void getLastPostsFollowersPageWhenPageSizeEquals1() {
        Pageable paging = PageRequest.of(0, 1, Sort.by("createdAt"));

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user1.getId(), paging);
        List<Post> content = lastPostsFollowers.getContent();

        Assertions.assertEquals(3, lastPostsFollowers.getTotalElements());
        Assertions.assertEquals(content.get(0), savePost1);
        Assertions.assertThrows(IndexOutOfBoundsException.class, () -> content.get(1));
    }

    // Без подписок лента показывает только собственные посты пользователя.
    @Test
    void getLastPostsFollowersWhenOnlyOwnPosts() {
        User user4 = User.builder()
                .name("MarinaRepo")
                .password(passwordEncoder.encode("444"))
                .email("marina.repo@test.local")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .build();

        Post post3 = Post.builder()
                .createdAt(LocalDateTime.now().plusSeconds(60))
                .description("Description 3")
                .message("Message 3")
                .imageName("UUID + Date + picture3.jpg")
                .user(user4)
                .build();

        userRepository.save(user4);
        Post savePost3 = postRepository.save(post3);

        Pageable paging = PageRequest.of(0, 3, Sort.by("createdAt"));

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user4.getId(), paging);

        Assertions.assertEquals(1, lastPostsFollowers.getTotalElements());
        Assertions.assertEquals(savePost3, lastPostsFollowers.getContent().get(0));
    }
}
