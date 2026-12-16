package com.utochkin.kafkaconsumerforsma.listener;

import com.utochkin.common.dto.PostCreatedEvent;
import com.utochkin.kafkaconsumerforsma.models.User;
import com.utochkin.kafkaconsumerforsma.services.interfaces.PostService;
import com.utochkin.kafkaconsumerforsma.utils.BaseSpringTestFull;
import org.apache.kafka.clients.consumer.ConsumerRecord;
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
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Интеграционные тесты (testcontainers): сообщение реально проходит через
 * Kafka и попадает в листенер. Тесты без DLT вызывают handlePostNotification
 * вручную (auto-startup=false); DLT-тесты стартуют контейнер «post-notification»
 * из реестра и читают мёртвую очередь.
 *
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
    @Autowired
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
    // PostCreatedEvent заполнен целиком: раньше @JsonProperty(READ_ONLY) вырезал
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

        // createdAt — целая минута: формат PostCreatedEvent "yyyy-MM-dd HH:mm"
        // обрезает секунды, иначе объект после круга через Kafka не равен исходному.
        PostCreatedEvent postDto = PostCreatedEvent.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .imageName("uuid <date> picture.jpg")
                .imageLink("http://localhost:9000/images/uuid_date_picture.jpg")
                .createdAt(LocalDateTime.of(2024, 3, 19, 16, 58))
                .authorName("Sergey")
                .eventId("7fa3c6f2-8dee-4eff-aa0b-48e4f4a4c0ef")
                .build();

        send(postDto, user.getId());

        ConsumerRecord<Long, PostCreatedEvent> actual = readOutboundMessage("topic-notification-user");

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
        PostCreatedEvent postDto = PostCreatedEvent.builder()
                .id(1L)
                .description("New description")
                .message("New message")
                .authorName("Sergey")
                .eventId("duplicate-delivery-integration-1")
                .build();

        send(postDto, 1L);

        ConsumerRecord<Long, PostCreatedEvent> actual = readOutboundMessage("topic-notification-user");

        // Первая обработка: письмо подписчику ушло, маркер закоммичен.
        listener.handlePostNotification(actual);

        // Повторная доставка той же записи: пропускается без второго письма
        // и без исключения (иначе Kafka загонит событие в бесконечный ретрай и DLT).
        Assertions.assertDoesNotThrow(() -> listener.handlePostNotification(actual));

        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
    }

    // «Ядовитое» сообщение (значение, которое не разбирается в
    // PostCreatedEvent): ErrorHandlingDeserializer превращает его в сбойную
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
            // JSON-строка вместо объекта PostCreatedEvent — десериализация
            // падает, листенер не вызывается ни разу. Ключ 999 уникален:
            // контейнер с earliest потребит и записи прошлых тестов (ключ 1),
            // never-проверка не должна их ловить.
            kafkaTemplate.send("topic-notification-user", 999L, "not-a-post-created-event")
                    .get(10, TimeUnit.SECONDS);

            ConsumerRecord<Long, byte[]> deadLetter = readDltMessage("topic-notification-user.DLT");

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
        PostCreatedEvent event = PostCreatedEvent.builder()
                .id(1L)
                .description("description")
                .message("message")
                .authorName("Sergey")
                .eventId("listener-failure-retry-1")
                .build();
        // Постоянный сбой обработки: ретраи не помогут, после 4 попыток — DLT.
        doThrow(new RuntimeException("временный сбой обработки")).when(postService).notifySubscribersAboutPost(eq(777L), any(PostCreatedEvent.class));

        MessageListenerContainer container = listenerRegistry.getListenerContainer("post-notification");
        Assertions.assertNotNull(container);
        container.start();
        try {
            kafkaTemplate.send("topic-notification-user", 777L, event).get(10, TimeUnit.SECONDS);

            // 4 попытки + паузы 1с/2с/4с ~ 7 секунд — ждём запись в DLT.
            ConsumerRecord<Long, byte[]> deadLetter = readDltMessage("topic-notification-user.DLT");

            Assertions.assertEquals(777L, deadLetter.key());
            // Ровно 4 попытки — как заявлено в конфигурации backoff.
            verify(postService, times(4)).notifySubscribersAboutPost(eq(777L), any(PostCreatedEvent.class));
            boolean hasDltHeaders = Arrays.stream(deadLetter.headers().toArray()).anyMatch(header -> header.key().startsWith("kafka_dlt-"));
            Assertions.assertTrue(hasDltHeaders, "DLT-запись должна нести служебные заголовки recoverer'а");
        } finally {
            container.stop();
        }
    }
}
