package com.utochkin.kafkaproducerforsma.repository;

import com.utochkin.kafkaproducerforsma.models.Post;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

// Профиль "it" поднимает одноразовый postgres в testcontainers и применяет
// схему Liquibase — тесты не зависят от содержимого локальной БД.
// Идентификаторы не задаются вручную: IDENTITY присваивает их сразу при
// persist, поэтому связанные сущности видны друг другу без ухищрений с merge.
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PostRepositoryTest {
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PostRepository postRepository;
    PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private User user1;
    private User user2;
    private User user3;
    private Post post1;
    private Post post2;
    private Post savePost1;
    private Post savePost2;

    @BeforeEach
    void setUp() {
        // Имена и почта уникальны: в БД уже есть сиды Liquibase (Sergey, Ilya...).
        user1 = User.builder()
                .name("SergeyRepo")
                .password(passwordEncoder.encode("111"))
                .email("sergey.repo@test.local")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
                .build();

        user2 = User.builder()
                .name("IlyaRepo")
                .password(passwordEncoder.encode("222"))
                .email("ilya.repo@test.local")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
                .build();

        user3 = User.builder()
                .name("AlinaRepo")
                .password(passwordEncoder.encode("333"))
                .email("alina.repo@test.local")
                .role(Role.ROLE_USER)
                .followers(new HashSet<>())
                .posts(new ArrayList<>())
                .build();

        post1 = Post.builder()
                .createdAt(LocalDateTime.now())
                .description("Description 1")
                .message("Message 1")
                .imageName("UUID + Date + picture1.jpg")
                .imageLink("http://localhost:9000/images/UUID_Date_picture1.jpg")
                .user(user2)
                .build();

        post2 = Post.builder()
                .createdAt(LocalDateTime.now().plusSeconds(30))
                .description("Description 1")
                .message("Message 2")
                .imageName("UUID + Date + picture2.jpg")
                .imageLink("http://localhost:9000/images/UUID_Date_picture2.jpg")
                .user(user3)
                .build();

        user2.setPosts(List.of(post1));
        user3.setPosts(List.of(post2));
        user2.addFollower(user1);
        user3.addFollower(user1);

        // Сначала пользователи (с ними FK постов и подписок), затем посты.
        userRepository.save(user1);
        userRepository.save(user2);
        userRepository.save(user3);
        savePost1 = postRepository.save(post1);
        savePost2 = postRepository.save(post2);
    }

    // Лента по возрастанию времени создания.
    @Test
    void getLastPostsFollowersASC() {
        Pageable paging = PageRequest.of(0, 2, Sort.by("created_at"));

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user1.getId(), paging);
        List<Post> content = lastPostsFollowers.getContent();

        Assertions.assertEquals(2, lastPostsFollowers.getTotalElements());
        Assertions.assertEquals(content.get(0), savePost1);
        Assertions.assertEquals(content.get(1), savePost2);
    }


    // Лента по убыванию времени создания.
    @Test
    void getLastPostsFollowersDESC() {
        Pageable paging = PageRequest.of(0, 2, Sort.by("created_at").descending());

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user1.getId(), paging);
        List<Post> content = lastPostsFollowers.getContent();

        Assertions.assertEquals(2, lastPostsFollowers.getTotalElements());
        Assertions.assertEquals(content.get(0), savePost2);
        Assertions.assertEquals(content.get(1), savePost1);
    }

    // Вторая страница пуста, но totalElements сохраняется.
    @Test
    void getLastPostsFollowersPageWhereThereAreNoPosts() {
        Pageable paging = PageRequest.of(1, 2, Sort.by("created_at"));

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user1.getId(), paging);
        List<Post> content = lastPostsFollowers.getContent();

        Assertions.assertEquals(2, lastPostsFollowers.getTotalElements());
        Assertions.assertThrows(IndexOutOfBoundsException.class, () -> content.get(0));
    }

    // Пагинация: страница размером 1 содержит только первый пост.
    @Test
    void getLastPostsFollowersPageWhenPageSizeEquals1() {
        Pageable paging = PageRequest.of(0, 1, Sort.by("created_at"));

        Page<Post> lastPostsFollowers = postRepository.getLastPostsFollowers(user1.getId(), paging);
        List<Post> content = lastPostsFollowers.getContent();

        Assertions.assertEquals(2, lastPostsFollowers.getTotalElements());
        Assertions.assertEquals(content.get(0), savePost1);
        Assertions.assertThrows(IndexOutOfBoundsException.class, () -> content.get(1));
    }
}
