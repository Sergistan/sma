package com.utochkin.kafkaproducerforsma.utils;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.LongDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * База интеграционных тестов producer'а: поднимает настоящие Kafka и Redis
 * в Docker и даёт тестам потребителя для проверки доставки событий.
 *
 * Жизненным циклом контейнеров управляет расширение Testcontainers
 * (@Container): контейнеры поднимаются до тестов класса и останавливаются
 * после него. Каждый класс получает чистые брокер и кэш (никаких
 * сохранённых offset'ов и значений кэша).
 *
 * Контекст Spring помечен @DirtiesContext(AFTER_CLASS): после перезапуска
 * контейнеры получают новые порты, а закэшированный контекст держал бы
 * старые и подключался бы к мёртвым контейнерам.
 *
 * Гарантия класса: интеграционные тесты идут на настоящих Kafka и Redis,
 * а состояние брокера и кэша не протекает между классами.
 */
@SpringBootTest
@Testcontainers
@ActiveProfiles("it")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public class BaseSpringTestFull {
    static String DOCKER_IMAGE_KAFKA = "confluentinc/cp-kafka:7.4.0";

    // @Container: старт/стоп контейнеров делает расширение Testcontainers.
    @Container
    static final KafkaContainer kafkaContainer = new KafkaContainer(DockerImageName.parse(DOCKER_IMAGE_KAFKA));

    @Container
    static final GenericContainer<?> redisContainer = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withCommand("redis-server", "--requirepass", "testpassword")
            .withExposedPorts(6379);

    // Уровень protected: outbox-тест читает консьюмер напрямую (поиск записи по eventId).
    protected static Consumer<Long, String> kafkaConsumer;

    // Читает одно сообщение из топика (используется тестами продюсера и листенера).
    // Таймаут 5 секунд: сообщение к этому моменту уже опубликовано, поэтому
    // долгое ожидание — признак зависшего теста, а не норма.
    protected ConsumerRecord<Long, String> readOutboundMessage(String outboundTopic) {
        kafkaConsumer.subscribe(List.of(outboundTopic));
        ConsumerRecord<Long, String> record =
                KafkaTestUtils.getSingleRecord(kafkaConsumer, outboundTopic, Duration.ofSeconds(5));
        // Offset фиксируем явно: следующий тест подписывается заново, и позиция
        // потребителя после ребаланса сбрасывается на committed offset. Без
        // commit следующий тест прочитал бы запись предыдущего.
        kafkaConsumer.commitSync();
        return record;
    }

    // Подключает тест к контейнерам Kafka и Redis.
    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafkaContainer::getBootstrapServers);
        registry.add("spring.kafka.consumer.bootstrap-servers", kafkaContainer::getBootstrapServers);
        registry.add("spring.kafka.producer.bootstrap-servers", kafkaContainer::getBootstrapServers);

        registry.add("spring.data.redis.host", redisContainer::getHost);
        registry.add("spring.data.redis.port", () -> String.valueOf(redisContainer.getMappedPort(6379)));
        registry.add("spring.data.redis.password", () -> "testpassword");

        kafkaConsumer = prepareConsumer();
    }

    // Тестовый потребитель Kafka с уникальной группой: смещение начинается
    // с начала, поэтому тесты читают только свои записи.
    static private Consumer<Long, String> prepareConsumer() {
        // Имя группы уникально на каждый запуск: в группе не остаются offset'ы
        // прошлых прогонов, поэтому тест всегда читает свежие записи.
        String groupId = "integration-test-" + UUID.randomUUID();
        Map<String, Object> consumerProps = KafkaTestUtils.consumerProps(kafkaContainer.getBootstrapServers(), groupId, "true");
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        return new DefaultKafkaConsumerFactory<>(consumerProps, new LongDeserializer(), new StringDeserializer()).createConsumer();
    }

    // Тестовый потребитель создан вручную (не Spring-бин), поэтому закрывает
    // его сам тест: иначе соединение с брокером жило бы до конца JVM.
    @AfterAll
    static void closeKafkaConsumer() {
        if (kafkaConsumer != null) {
            kafkaConsumer.close();
        }
    }
}
