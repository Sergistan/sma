package com.utochkin.kafkaconsumerforsma.repositories;

import com.utochkin.kafkaconsumerforsma.models.User;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

/**
 * Тесты JPQL-проекции findFollowerEmails на настоящем PostgreSQL
 * (Testcontainers).
 *
 * Запрос отдаёт только email'ы подписчиков одним запросом — без загрузки
 * сущностей User и без ленивой инициализации коллекции followers. Моками
 * такую форму запроса не проверить: проверять тут нечего, кроме реального
 * SQL и его плана, поэтому тесты идут на живой PostgreSQL тем же способом,
 * что и producer-овский OutboxMessageRepositoryTest.
 *
 * Фикстуры (initscript.sql): пользователь 1 (Sergey) и 2 (Ilya), подписчик
 * user1 -> user2, то есть у пользователя 1 один подписчик с email
 * dzaga73i98@gmail.com.
 *
 * Гарантия класса: рассылка получает адреса одним запросом и без единой
 * загрузки сущности User — коллекция подписчиков остаётся
 * неинициализированной, а лишних запросов (N+1) не возникает.
 */
@ActiveProfiles("it")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class UserRepositoryTest {

    private static final Long AUTHOR_ID = 1L;
    private static final Long AUTHOR_WITHOUT_FOLLOWERS_ID = 2L;
    private static final String FOLLOWER_EMAIL = "dzaga73i98@gmail.com";
    // Второй подписчик добавляется прямо в тесте: правка общей фикстуры
    // не нужна — данные живут внутри тестовой транзакции (@DataJpaTest
    // откатывает её), поэтому другие тесты модуля их не видят.
    private static final long SECOND_FOLLOWER_ID = 3L;
    private static final String SECOND_FOLLOWER_EMAIL = "alina@example.com";

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    // У пользователя 1 один подписчик — возвращается ровно его email.
    @Test
    void findFollowerEmailsReturnsFollowerEmail() {
        List<String> emails = userRepository.findFollowerEmails(AUTHOR_ID);

        Assertions.assertEquals(List.of(FOLLOWER_EMAIL), emails,
                "Должен вернуться email единственного подписчика пользователя 1");
    }

    // У пользователя 2 подписчиков нет — пустой список, а не null: сервис
    // рассылки работает с результатом как со списком.
    @Test
    void findFollowerEmailsReturnsEmptyForUserWithoutFollowers() {
        List<String> emails = userRepository.findFollowerEmails(AUTHOR_WITHOUT_FOLLOWERS_ID);

        Assertions.assertNotNull(emails, "Репозиторий не должен возвращать null");
        Assertions.assertTrue(emails.isEmpty(), "У пользователя без подписчиков список должен быть пустым");
    }

    // Несуществующий автор (пост удалили, id не найден) — тоже пустой
    // список: рассылка об этом событии просто ничего не отправит, но
    // событие не должно падать и уходить в бесконечный Kafka-ретрай.
    @Test
    void findFollowerEmailsReturnsEmptyForUnknownUser() {
        List<String> emails = Assertions.assertDoesNotThrow(() -> userRepository.findFollowerEmails(9999L),
                "Несуществующий пользователь не должен ронять запрос");

        Assertions.assertNotNull(emails, "Репозиторий не должен возвращать null");
        Assertions.assertTrue(emails.isEmpty(), "У несуществующего пользователя подписчиков нет");
    }

    // Несколько подписчиков — возвращаются все: рассылка должна уйти
    // каждому подписчику, а не только первому.
    @Test
    void findFollowerEmailsReturnsAllFollowers() {
        insertSecondFollower();

        List<String> emails = userRepository.findFollowerEmails(AUTHOR_ID);

        Assertions.assertEquals(2, emails.size(), "Должны вернуться email'ы обоих подписчиков");
        Assertions.assertTrue(emails.contains(FOLLOWER_EMAIL), "В списке должен быть email первого подписчика");
        Assertions.assertTrue(emails.contains(SECOND_FOLLOWER_EMAIL), "В списке должен быть email второго подписчика");
    }

    // Проекция, а не загрузка сущностей: запрос возвращает только email
    // (одна колонка) и не трогает сущности User — ни самого автора, ни
    // подписчиков. Проверяем это счётчиками Hibernate Statistics: у
    // проекции ровно один выполненный запрос (никакого N+1) и ноль
    // загруженных/подтянутых сущностей.
    @Test
    void findFollowerEmailsDoesNotLoadUserEntities() {
        // Статистику включаем на лету: в профиле "it" флаг
        // hibernate.generate_statistics не включён, а production-конфиг
        // менять нельзя.
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            List<String> emails = userRepository.findFollowerEmails(AUTHOR_ID);

            Assertions.assertEquals(List.of(FOLLOWER_EMAIL), emails);
            Assertions.assertEquals(String.class, emails.get(0).getClass(),
                    "Результат проекции — строка (email), а не сущность User");
            Assertions.assertEquals(1, statistics.getQueryExecutionCount(),
                    "Проекция — это один запрос, без N+1 на подписчиков");
            Assertions.assertEquals(0, statistics.getEntityLoadCount(),
                    "Сущности User грузиться не должны: только колонка email");
            Assertions.assertEquals(0, statistics.getEntityFetchCount(),
                    "Догружать подписчиков по id тоже не нужно");

            // Коллекция followers у автора осталась неинициализированной:
            // сущность User вообще не участвовала в запросе.
            long loadsBefore = statistics.getEntityLoadCount();
            User author = userRepository.findById(AUTHOR_ID).orElseThrow();
            Assertions.assertTrue(statistics.getEntityLoadCount() > loadsBefore,
                    "Счётчик загрузок сущностей работает: findById загрузил User — иначе проверки выше обесценены");
            Assertions.assertFalse(entityManagerFactory.getPersistenceUnitUtil().isLoaded(author, "followers"),
                    "Коллекция followers не должна инициализироваться — email'ы берутся проекцией");
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    // Второй подписчик автора 1. Пользователь добавляется явным id: после
    // ручных insert'ов с id=1 и id=2 последовательность users_id_seq
    // осталась на 1, и вставка без id получила бы уже занятый id=1.
    private void insertSecondFollower() {
        jdbcTemplate.update("insert into users (id, name, password, email, role) values (?, ?, ?, ?, ?)",
                SECOND_FOLLOWER_ID, "Alina", "hash", SECOND_FOLLOWER_EMAIL, "ROLE_USER");
        // Сдвигаем последовательность: операция setval в postgres не
        // откатывается вместе с транзакцией, поэтому следующая вставка
        // без явного id (IDENTITY) не упрётся в занятый id.
        jdbcTemplate.execute("select setval('users_id_seq', " + SECOND_FOLLOWER_ID + ")");
        jdbcTemplate.update("insert into followers (user_id, follower_id) values (?, ?)",
                AUTHOR_ID, SECOND_FOLLOWER_ID);
    }
}
