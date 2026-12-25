package com.utochkin.kafkaconsumerforsma.utils;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.LongDeserializer;
import org.apache.kafka.common.serialization.LongSerializer;
import org.junit.jupiter.api.AfterAll;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * База интеграционных тестов consumer'а: поднимает настоящий Kafka в Docker
 * и даёт тестам продюсер и потребителя для проверки сквозного пути
 * «событие -> Kafka -> листенер -> письмо подписчику».
 * <p>
 * Жизненный цикл контейнера ведёт расширение Testcontainers (@Container):
 * контейнер поднимается до тестов класса и останавливается после него, то
 * есть жизненным циклом управляет не тестовый код, а JUnit-расширение.
 * Побочный эффект — полезный: каждый класс получает чистый брокер (пустые
 * топики, никаких сохранённых offset'ов).
 * <p>
 * Контекст Spring помечен @DirtiesContext(AFTER_CLASS): после перезапуска
 * контейнер получает новый порт, а закэшированный контекст держал бы старые
 * bootstrap-servers и подключался бы к мёртвому брокеру.
 */
@SpringBootTest
@Testcontainers
@ActiveProfiles("it")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public class BaseSpringTestFull {
    static final String DOCKER_IMAGE_KAFKA = "confluentinc/cp-kafka:7.4.0";
    // Топик с уведомлениями и его DLT-топик: тесты этого модуля всегда
    // работают именно с ними, поэтому имена заданы один раз здесь.
    static final String TOPIC_NOTIFICATION_USER = "topic-notification-user";
    static final String TOPIC_NOTIFICATION_USER_DLT = "topic-notification-user.DLT";

    // @Container: старт/стоп контейнера делает расширение Testcontainers.
    @Container
    static final KafkaContainer kafkaContainer = new KafkaContainer(DockerImageName.parse(DOCKER_IMAGE_KAFKA));

    protected static KafkaTemplate<Long, Object> kafkaTemplate;
    static DefaultKafkaProducerFactory<Long, Object> kafkaProducerFactory;
    static Consumer<Long, PostCreatedOrChangeEvent> kafkaConsumer;
    // Группа DLT-инспектора стабильна в пределах класса (иначе второй
    // DLT-тест прочитал бы записи первого) и уникальна между запусками
    // (в группе не остаются offset'ы прошлого прогона).
    static String dltInspectorGroup;

    // Читает ровно одну запись из топика. Таймаут 5 секунд: запись к этому
    // моменту уже опубликована, поэтому долгое ожидание — признак
    // зависшего теста, а не норма.
    protected ConsumerRecord<Long, PostCreatedOrChangeEvent> readOutboundMessage() {
        kafkaConsumer.subscribe(List.of(TOPIC_NOTIFICATION_USER));
        ConsumerRecord<Long, PostCreatedOrChangeEvent> record = KafkaTestUtils.getSingleRecord(kafkaConsumer, TOPIC_NOTIFICATION_USER, Duration.ofSeconds(5));
        // Offset фиксируем явно: следующий тест подписывается заново, и позиция
        // потребителя после ребаланса сбрасывается на committed offset. Без
        // commit следующий тест прочитал бы запись предыдущего (а при
        // переиспользовании группы — запись прошлого прогона).
        kafkaConsumer.commitSync();
        return record;
    }

    // Читает запись из DLT-топика сырыми байтами: «ядовитое» сообщение не
    // десериализуется в PostCreatedOrChangeEvent, поэтому отдельный потребитель с
    // ByteArrayDeserializer — он видит тело записи, а не интерпретацию.
    protected ConsumerRecord<Long, byte[]> readDltMessage() {
        Map<String, Object> props = KafkaTestUtils.consumerProps(kafkaContainer.getBootstrapServers(), dltInspectorGroup, "true");
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<Long, byte[]> dltConsumer = new DefaultKafkaConsumerFactory<>(
                props, new LongDeserializer(), new ByteArrayDeserializer()).createConsumer()) {
            dltConsumer.subscribe(List.of(TOPIC_NOTIFICATION_USER_DLT));
            return KafkaTestUtils.getSingleRecord(dltConsumer, TOPIC_NOTIFICATION_USER_DLT, Duration.ofSeconds(30));
        }
    }

    // Читает из DLT запись с ЗАДАННЫМ ключом: у «ядовитой» записи с битым
    // ключом LongDeserializer ключ не разобрал бы, поэтому и здесь ключ
    // читается сырыми байтами. Записей в DLT накапливается несколько (по
    // одной на тест), поэтому перебираем их, пока нужная не найдётся.
    protected ConsumerRecord<byte[], byte[]> readDltMessageWithKey(byte[] expectedKey) {
        String group = "dlt-inspector-" + UUID.randomUUID();
        Map<String, Object> props = KafkaTestUtils.consumerProps(kafkaContainer.getBootstrapServers(), group, "true");
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<byte[], byte[]> dltConsumer = new DefaultKafkaConsumerFactory<>(
                props, new ByteArrayDeserializer(), new ByteArrayDeserializer()).createConsumer()) {
            dltConsumer.subscribe(List.of(TOPIC_NOTIFICATION_USER_DLT));
            long deadline = System.currentTimeMillis() + 30_000;
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<byte[], byte[]> records = dltConsumer.poll(Duration.ofSeconds(1));
                for (ConsumerRecord<byte[], byte[]> record : records) {
                    if (Arrays.equals(record.key(), expectedKey)) {
                        return record;
                    }
                }
            }
        }
        throw new AssertionError("В DLT не найдена запись с ожидаемым ключом в топике "
                + TOPIC_NOTIFICATION_USER_DLT);
    }

    // Гарантия того, что и стандартная автоконфигурация Spring Boot, и
    // настройки отдельных producer/consumer используют один и тот же
    // тестовый Kafka-кластер; заодно готовятся клиенты тестов.
    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafkaContainer::getBootstrapServers);
        registry.add("spring.kafka.consumer.bootstrap-servers", kafkaContainer::getBootstrapServers);
        registry.add("spring.kafka.producer.bootstrap-servers", kafkaContainer::getBootstrapServers);

        kafkaTemplate = prepareKafkaTemplate();
        kafkaConsumer = prepareConsumer();
        dltInspectorGroup = "dlt-inspector-" + UUID.randomUUID();
    }

    // Готовит продюсер тестов: ключ сериализуется LongSerializer'ом (id
    // автора), значение — JsonSerializer'ом (PostCreatedOrChangeEvent), поэтому
    // тест пишет в топик ровно то, что ждёт потребитель.
    static private KafkaTemplate<Long, Object> prepareKafkaTemplate() {
        Map<String, Object> producerProps = KafkaTestUtils.producerProps(kafkaContainer.getBootstrapServers());
        producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, LongSerializer.class);
        producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        // Идемпотентность продюсера — это защита от дублей ВНУТРИ одной
        // сессии (брокер отбрасывает повтор при ретрае). Это НЕ идемпотентность
        // приложения: релей outbox может упасть между send и пометкой sentAt и
        // отправить событие повторно уже в новой сессии, а Kafka может
        // перебалансировать группу и отдать запись другому потребителю.
        // Прикладной уровень защиты от дублей — eventId: consumer дедупит по
        // нему в processed_messages (см. PostServiceImpl).
        producerProps.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        producerProps.put(ProducerConfig.RETRIES_CONFIG, 5);

        kafkaProducerFactory = new DefaultKafkaProducerFactory<>(producerProps);
        return new KafkaTemplate<>(kafkaProducerFactory);
    }

    // Готовит потребителя тестов: ключ читается LongDeserializer'ом, значение
    // — JsonDeserializer'ом PostCreatedOrChangeEvent, то есть тест видит те же
    // объекты, что и настоящий листенер consumer'а.
    static private Consumer<Long, PostCreatedOrChangeEvent> prepareConsumer() {
        // Имя группы уникально на каждый запуск: в группе не остаются offset'ы
        // прошлых прогонов, поэтому тест всегда читает свежие записи.
        String groupId = "integration-test-" + UUID.randomUUID();
        Map<String, Object> consumerProps = KafkaTestUtils.consumerProps(kafkaContainer.getBootstrapServers(), groupId, "true");
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        // Не мёртвый конфиг: DefaultKafkaConsumerFactory вызывает configure(props)
        // на переданном инстансе JsonDeserializer, и доверенные пакеты нужны для
        // разбора заголовков типов (__TypeId__ от JsonSerializer).
        consumerProps.put(JsonDeserializer.TRUSTED_PACKAGES, "*");

        return new DefaultKafkaConsumerFactory<>(consumerProps, new LongDeserializer(), new JsonDeserializer<PostCreatedOrChangeEvent>()).createConsumer();
    }

    // Тестовые клиенты Kafka созданы вручную (не Spring-бины), поэтому их
    // закрывает тест: иначе соединение с брокером жило бы до конца JVM.
    @AfterAll
    static void closeKafkaClients() {
        if (kafkaConsumer != null) {
            kafkaConsumer.close();
        }
        if (kafkaProducerFactory != null) {
            kafkaProducerFactory.destroy();
        }
    }

    // Публикация события в топик уведомлений: ключ — id автора, значение —
    // PostCreatedOrChangeEvent. Отправка синхронная, чтобы тест сразу читал то,
    // что реально легло в брокер.
    public void send(PostCreatedOrChangeEvent post, Long userId) {
        kafkaTemplate.send("topic-notification-user", userId, post);
    }

    // Адрес брокера для тестов, которым нужен свой клиент Kafka: контейнер
    // живёт в этом пакете, наружу поле не выставляется.
    protected String bootstrapServers() {
        return kafkaContainer.getBootstrapServers();
    }
}
