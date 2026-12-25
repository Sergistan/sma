package com.utochkin.kafkaconsumerforsma.listener;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.common.entity.User;
import com.utochkin.kafkaconsumerforsma.services.interfaces.PostService;
import com.utochkin.kafkaconsumerforsma.utils.BaseSpringTestFull;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Интеграционные тесты (Testcontainers): сообщение реально проходит через
 * Kafka и попадает в листенер. Тесты без DLT вызывают handlePostNotification
 * вручную (auto-startup=false); DLT-тесты стартуют контейнер «post-notification»
 * из реестра и читают мёртвую очередь.
 * <p>
 * Порядок фиксирован @Order: ручные тесты идут первыми — DLT-тесты оставляют
 * в топике записи, которые ломают getSingleRecord последующих опросов
 * тест-потребителя.
 */
@Transactional
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class KafkaListenerServiceTest extends BaseSpringTestFull {

    @Autowired
    private PostNotificationListener listener;

    // Реестр контейнеров @KafkaListener: тесты DLT стартуют контейнер
    // «post-notification» вручную (auto-startup=false).
    // Реестр слушателей создаёт автоконфигурация Spring Kafka, поэтому
    // статически IDEA не может найти этот бин — отключаем ложное
    // предупреждение.
    @Autowired
    //noinspection SpringJavaInjectionPointsAutowiringInspection
    private KafkaListenerEndpointRegistry listenerRegistry;

    // SMTP замокан: тест не ходит в реальную почту (яндекс-кредиты не нужны,
    // тест не зависит от доступности ящика), но содержимое письма проверяется.
    @MockBean
    private JavaMailSender javaMailSender;

    // Шпион над реальным сервисом: только тесту ретраев нужен сбой обработки,
    // остальные тесты идут через настоящую логику.
    @SpyBean
    private PostService postService;

    // Сообщение проходит полный путь Kafka -> листенер -> письмо подписчику.
    // PostCreatedOrChangeEvent заполнен целиком: раньше @JsonProperty(READ_ONLY) вырезал
    // imageLink/createdAt при десериализации, и письмо приходило без ссылки
    // на картинку и даты публикации — assertEquals и проверки текста письма
    // ловят возврат такой регрессии.
    @Test
    @Order(1)
    void listen() {
        User user = User.builder()
                .id(1L)
                .name("Sergey")
                .password("111")
                .email("sergistan.utochkin@yandex.ru")
                .build();

        // Поле createdAt — целая минута: формат PostCreatedOrChangeEvent "yyyy-MM-dd HH:mm"
        // обрезает секунды, иначе объект после круга через Kafka не равен исходному.
        PostCreatedOrChangeEvent postDto = PostCreatedOrChangeEvent.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
                .imageName("uuid <date> picture.jpg")
                .imageLink("http://localhost:9000/images/uuid_date_picture.jpg")
                .createdAt(LocalDateTime.of(2024, 3, 19, 16, 58))
                .authorName("Sergey")
                .eventId("7fa3c6f2-8dee-4eff-aa0b-48e4f4a4c0ef")
                .build();

        send(postDto, user.getId());

        ConsumerRecord<Long, PostCreatedOrChangeEvent> actual = readOutboundMessage();

        listener.handlePostNotification(actual);

        Assertions.assertEquals(user.getId(), actual.key());
        Assertions.assertEquals(postDto, actual.value());

        // Письмо ушло подписчику Sergey (Ilya из initscript.sql) и содержит
        // ссылку на картинку и дату публикации.
        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(mailCaptor.capture());
        SimpleMailMessage sent = mailCaptor.getValue();
        Assertions.assertNotNull(sent.getTo());
        Assertions.assertEquals("dzaga73i98@gmail.com", sent.getTo()[0]);
        Assertions.assertNotNull(sent.getText());
        Assertions.assertTrue(sent.getText().contains("http://localhost:9000/images/uuid_date_picture.jpg"),
                "Письмо должно содержать ссылку на картинку: " + sent.getText());
        Assertions.assertTrue(sent.getText().contains("2024-03-19 16:58"),
                "Письмо должно содержать дату публикации: " + sent.getText());
    }

    // Повторная доставка того же события (ребаланс группы, ретрай): дубль
    // должен тихо пропуститься — одно письмо, без исключения наружу.
    // NOT_SUPPORTED: тестовая транзакция откатила бы маркер дедупа вместе с
    // собой — сервису нужен реальный коммит, как в продакшене.
    @Test
    @Order(2)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void duplicateDeliveryIsSkippedQuietly() {
        PostCreatedOrChangeEvent postDto = PostCreatedOrChangeEvent.builder()
                .id(1L)
                .description("Новое описание")
                .message("Новое сообщение")
                .authorName("Sergey")
                .eventId("duplicate-delivery-integration-1")
                .build();

        send(postDto, 1L);

        ConsumerRecord<Long, PostCreatedOrChangeEvent> actual = readOutboundMessage();

        // Первая обработка: письмо подписчику ушло, маркер закоммичен.
        listener.handlePostNotification(actual);

        // Повторная доставка той же записи: пропускается без второго письма
        // и без исключения (иначе Kafka загонит событие в бесконечный ретрай и DLT).
        Assertions.assertDoesNotThrow(() -> listener.handlePostNotification(actual));

        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
    }

    // «Ядовитое» сообщение (значение, которое не разбирается в
    // PostCreatedOrChangeEvent): ErrorHandlingDeserializer превращает его в сбойную
    // запись, а DefaultErrorHandler восстанавливает её сразу, без ретраев —
    // повторный разбор бессмыслен. DeadLetterPublishingRecoverer публикует
    // исходные байты в topic-notification-user.DLT, и слушатель продолжает
    // работать: очередь не встаёт. Листенер (и бизнес-код) не вызывается
    // вовсе — DLT единственный способ увидеть такое событие.
    @Test
    @Order(3)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void poisonMessageGoesToDltImmediately() throws Exception {
        // Контейнер слушателя в тестах не стартует автоматически
        // (auto-startup=false) — поднимаем вручную по id: теперь он реально
        // поллит топик из своего потока, как в продакшене.
        MessageListenerContainer container = listenerRegistry.getListenerContainer("post-notification");
        Assertions.assertNotNull(container);
        container.start();
        try {
            // JSON-строка вместо объекта PostCreatedOrChangeEvent — десериализация
            // падает, листенер не вызывается ни разу. Ключ 999 уникален:
            // контейнер с earliest потребит и записи прошлых тестов (ключ 1),
            // never-проверка не должна их ловить.
            kafkaTemplate.send("topic-notification-user", 999L, "not-a-post-created-event")
                    .get(10, TimeUnit.SECONDS);

            ConsumerRecord<Long, byte[]> deadLetter = readDltMessage();

            Assertions.assertEquals(999L, deadLetter.key());
            // Запись прошла через DeadLetterPublishingRecoverer: он добавляет
            // служебные заголовки kafka_dlt-* с причиной и исходным топиком.
            boolean hasDltHeaders = Arrays.stream(deadLetter.headers().toArray()).anyMatch(header -> header.key().startsWith("kafka_dlt-"));
            Assertions.assertTrue(hasDltHeaders, "DLT-запись должна нести служебные заголовки recoverer'а");
            // Тело — исходные байты «ядовитого» сообщения (не пустые).
            Assertions.assertNotNull(deadLetter.value());
            Assertions.assertTrue(deadLetter.value().length > 0);
            // Бизнес-код для «ядовитой» записи не вызывался ни разу.
            verify(postService, never()).notifySubscribersAboutPost(eq(999L), any());
        } finally {
            container.stop();
        }
    }

    // Ошибка бизнес-логики (слушатель выбросил исключение): в отличие от
    // «ядовитых» записей ретраи уместны — DefaultErrorHandler повторяет запись
    // 4 попытки с паузами 1с -> 2с -> 4с (ExponentialBackOff из конфигурации),
    // и только после четвёртой неудачи DeadLetterPublishingRecoverer кладёт её
    // в DLT. times(4) фиксирует заявленное число попыток, слушатель жив.
    @Test
    @Order(4)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void listenerFailureIsRetriedFourTimesThenDlt() throws Exception {
        PostCreatedOrChangeEvent event = PostCreatedOrChangeEvent.builder()
                .id(1L)
                .description("description")
                .message("message")
                .authorName("Sergey")
                .eventId("listener-failure-retry-1")
                .build();
        // Постоянный сбой обработки: ретраи не помогут, после 4 попыток — DLT.
        doThrow(new RuntimeException("Временный сбой обработки")).when(postService).notifySubscribersAboutPost(eq(777L), any(PostCreatedOrChangeEvent.class));

        MessageListenerContainer container = listenerRegistry.getListenerContainer("post-notification");
        Assertions.assertNotNull(container);
        container.start();
        try {
            kafkaTemplate.send("topic-notification-user", 777L, event).get(10, TimeUnit.SECONDS);

            // 4 попытки + паузы 1с/2с/4с ~ 7 секунд — ждём запись в DLT.
            ConsumerRecord<Long, byte[]> deadLetter = readDltMessage();

            Assertions.assertEquals(777L, deadLetter.key());
            // Ровно 4 попытки — как заявлено в конфигурации backoff.
            verify(postService, times(4)).notifySubscribersAboutPost(eq(777L), any(PostCreatedOrChangeEvent.class));
            boolean hasDltHeaders = Arrays.stream(deadLetter.headers().toArray()).anyMatch(header -> header.key().startsWith("kafka_dlt-"));
            Assertions.assertTrue(hasDltHeaders, "DLT-запись должна нести служебные заголовки recoverer'а");
        } finally {
            container.stop();
        }
    }

    // Запись с ключом, который не является Long (id автора), раньше
    // исчезала молча: DLT-продюсер сериализовал ключ LongSerializer'ом,
    // получал byte[] и падал с ClassCastException — публикация не
    // удавалась, а запись считалась обработанной. Теперь ключ сохраняется
    // как есть, и запись видна в DLT.
    @Test
    @Order(5)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recordWithBrokenKeyReachesDlt() throws Exception {
        PostCreatedOrChangeEvent event = PostCreatedOrChangeEvent.builder()
                .id(1L)
                .description("description")
                .message("message")
                .authorName("Sergey")
                .eventId("broken-key-1")
                .build();
        byte[] brokenKey = "not-a-number".getBytes(StandardCharsets.UTF_8);

        MessageListenerContainer container = listenerRegistry.getListenerContainer("post-notification");
        Assertions.assertNotNull(container);
        container.start();
        try {
            // Отдельный продюсер: ключ не Long, а сырые байты.
            Map<String, Object> props = KafkaTestUtils.producerProps(bootstrapServers());
            props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
            props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
            DefaultKafkaProducerFactory<byte[], Object> brokenKeyProducerFactory =
                    new DefaultKafkaProducerFactory<>(props);
            try {
                new KafkaTemplate<>(brokenKeyProducerFactory)
                        .send("topic-notification-user", brokenKey, event).get(10, TimeUnit.SECONDS);
            } finally {
                // Продюсер создан вручную (не Spring-бин) — закрывает его тест.
                brokenKeyProducerFactory.destroy();
            }

            ConsumerRecord<byte[], byte[]> deadLetter = readDltMessageWithKey(brokenKey);

            Assertions.assertArrayEquals(brokenKey, deadLetter.key(), "Битый ключ должен сохраниться как есть");
            Assertions.assertNotNull(deadLetter.value());
            Assertions.assertTrue(deadLetter.value().length > 0);
        } finally {
            container.stop();
        }
    }

    // Группа потребителя — из конфига (spring.kafka.consumer.group-id), а
    // не id контейнера: раньше Spring молча использовал id как group.id,
    // и настройка из конфига не действовала (а переименование id тихо
    // сбрасывало бы смещения группы).
    @Test
    @Order(6)
    void listenerUsesConfiguredConsumerGroup() {
        MessageListenerContainer container = listenerRegistry.getListenerContainer("post-notification");
        Assertions.assertNotNull(container);
        String groupId = container.getContainerProperties().getGroupId();
        Assertions.assertNotEquals("post-notification", groupId,
                "ID контейнера не должен становиться именем группы");
        Assertions.assertEquals("test-group", groupId,
                "Группа должна совпадать с spring.kafka.consumer.group-id");
    }
}
