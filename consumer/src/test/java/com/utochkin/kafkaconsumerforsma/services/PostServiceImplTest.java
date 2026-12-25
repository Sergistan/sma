package com.utochkin.kafkaconsumerforsma.services;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaconsumerforsma.exceptions.NotificationDeliveryException;
import com.utochkin.kafkaconsumerforsma.models.DeliveryStatus;
import com.utochkin.kafkaconsumerforsma.models.NotificationDelivery;
import com.utochkin.kafkaconsumerforsma.models.NotificationDeliveryId;
import com.utochkin.kafkaconsumerforsma.repositories.NotificationDeliveryRepository;
import com.utochkin.kafkaconsumerforsma.repositories.UserRepository;
import com.utochkin.kafkaconsumerforsma.services.impl.PostServiceImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Правила рассылки уведомлений: подписчик получает одно письмо на событие;
 * недоставленное письмо не теряется (строка остаётся PENDING и уходит
 * повторно), уже доставленное не дублируется (строка SENT); сбой одного
 * адресата не мешает остальным, но заставляет Kafka повторить событие.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PostServiceImplTest {

    private static final Long AUTHOR_ID = 2L;
    private static final String FOLLOWER_EMAIL = "dzaga73i98@gmail.com";
    private static final String EVENT_ID = "event-1";
    // Фикстура повторяет реальный payload producer'а: presigned-ссылка уже
    // лежит в событии (producer/PostServiceImpl.java:189). Пока imageLink в
    // фикстуре был null, ветка «ссылка есть» в unit-тестах не проверялась
    // вовсе, а null-ветка была фоном для всего класса.
    private static final String IMAGE_LINK = "http://localhost:9000/images/uuid_date_picture.jpg";
    private static final String IMAGE_NAME = "uuid_date_picture.jpg";

    @Mock
    private UserRepository userRepository;
    @Mock
    private NotificationDeliveryRepository deliveryRepository;
    @Mock
    private JavaMailSender javaMailSender;
    @Mock
    private PlatformTransactionManager transactionManager;

    private PostServiceImpl postService;
    private PostCreatedOrChangeEvent postDto;

    // Готовит сервис над моками и собирает тестовое событие. TransactionTemplate
    // поверх мока менеджера: транзакция «стартует», callback выполняется,
    // коммит — no-op. БД не нужна.
    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        postService = new PostServiceImpl(userRepository, deliveryRepository,
                javaMailSender, new TransactionTemplate(transactionManager), "test@sma.local");

        postDto = PostCreatedOrChangeEvent.builder()
                .id(1L)
                .createdAt(LocalDateTime.parse("2024-03-19T16:58"))
                .description("Description 1")
                .message("Message 1")
                .imageName(IMAGE_NAME)
                .imageLink(IMAGE_LINK)
                .authorName("Ilya")
                .eventId(EVENT_ID)
                .build();
    }

    // Строка доставки в статусе PENDING: её и нужно отправить.
    // Адресат лежит во встроенном ключе (eventId, recipient) — так же, как
    // в настоящей сущности.
    private NotificationDelivery pending(String recipient) {
        NotificationDelivery delivery = new NotificationDelivery();
        delivery.setId(new NotificationDeliveryId(EVENT_ID, recipient));
        delivery.setStatus(DeliveryStatus.PENDING);
        delivery.setCreatedAt(LocalDateTime.now());
        return delivery;
    }

    // Есть подписчик — письмо уходит ровно один раз, строка доставки
    // помечается SENT, и в тексте есть ссылка на картинку и дата публикания.
    @Test
    void notifySubscribersAboutPost() {
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(0L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of(pending(FOLLOWER_EMAIL)));
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, times(1)).send(mailCaptor.capture());
        Assertions.assertTrue(Objects.requireNonNull(mailCaptor.getValue().getText()).contains(IMAGE_LINK),
                "Письмо должно содержать ссылку на картинку: " + mailCaptor.getValue().getText());
        Assertions.assertTrue(mailCaptor.getValue().getText().contains("2024-03-19 16:58"),
                "Письмо должно содержать дату публикации: " + mailCaptor.getValue().getText());
        // Строка доставки создана (событие обрабатывается впервые) и
        // помечена доставленной.
        verify(deliveryRepository).insertIgnore(EVENT_ID, FOLLOWER_EMAIL);
        verify(deliveryRepository).markStatus(eq(EVENT_ID), eq(FOLLOWER_EMAIL),
                eq(DeliveryStatus.SENT), any(LocalDateTime.class));
    }

    // Нет подписчиков (или автора нет) — писем не будет, строк доставки
    // тоже: событие не гоняется по ретраям и DLT.
    @Test
    void notifySubscribersAboutPostWhenNoFollowers() {
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of());

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
        verify(deliveryRepository, never()).insertIgnore(any(), any());
    }

    // Пустые createdAt/imageLink не роняют формирование письма: вместо
    // пустых значений подставляются «неизвестна» и «нет картинки».
    @Test
    void notifySubscribersAboutPostWithNullFieldsDoesNotFail() {
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(0L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of(pending(FOLLOWER_EMAIL)));
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));
        PostCreatedOrChangeEvent postDtoWithoutDate = PostCreatedOrChangeEvent.builder()
                .description("Description")
                .message("Message")
                .eventId(EVENT_ID)
                .build();

        Assertions.assertDoesNotThrow(() -> postService.notifySubscribersAboutPost(AUTHOR_ID, postDtoWithoutDate));

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, times(1)).send(mailCaptor.capture());
        Assertions.assertTrue(Objects.requireNonNull(mailCaptor.getValue().getText()).contains("нет картинки"),
                "Вместо null-ссылки должно быть 'нет картинки': " + mailCaptor.getValue().getText());
        Assertions.assertTrue(mailCaptor.getValue().getText().contains("неизвестна"),
                "Вместо null-даты должно быть 'неизвестна': " + mailCaptor.getValue().getText());
    }

    // Сбой доставки одному адресату не останавливает остальных: оба письма
    // обрабатываются. Но событие возвращается с ошибкой — Kafka повторит
    // его, и повтор доставит только недоставленное письмо.
    @Test
    void failedEmailDoesNotStopOtherRecipients() {
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(0L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of(pending(FOLLOWER_EMAIL), pending("alina@example.com")));
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL, "alina@example.com"));
        doAnswer(invocation -> {
            SimpleMailMessage msg = invocation.getArgument(0);
            Assertions.assertNotNull(msg.getTo());
            if (FOLLOWER_EMAIL.equals(msg.getTo()[0])) {
                throw new MailSendException("SMTP недоступно!");
            }
            return null;
        }).when(javaMailSender).send(any(SimpleMailMessage.class));

        Assertions.assertThrows(NotificationDeliveryException.class,
                () -> postService.notifySubscribersAboutPost(AUTHOR_ID, postDto));

        verify(javaMailSender, times(2)).send(any(SimpleMailMessage.class));
        // Строка недоставленного адресата НЕ помечена SENT: она остаётся
        // в очереди повторной доставки. Успешно доставленного — помечена.
        verify(deliveryRepository, never()).markStatus(eq(EVENT_ID), eq(FOLLOWER_EMAIL),
                any(DeliveryStatus.class), any(LocalDateTime.class));
        verify(deliveryRepository).markStatus(eq(EVENT_ID), eq("alina@example.com"),
                eq(DeliveryStatus.SENT), any(LocalDateTime.class));
    }

    // Главное свойство новой схемы: недоставленное письмо не теряется —
    // его строка остаётся PENDING, и при повторе события уходит заново.
    // Уже доставленное (SENT) при этом повторно не отправляется.
    @Test
    void pendingDeliveryIsRetriedAndSentOneIsNot() {
        // Строки события уже созданы (событие видели раньше), но одно
        // письмо осталось недоставленным — например, процесс упал между
        // отправкой и отметкой SENT.
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(1L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of(pending(FOLLOWER_EMAIL)));
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        // Недоставленное письмо ушло повторно.
        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
        // Строки не пересоздаются: событие уже известно.
        verify(deliveryRepository, never()).insertIgnore(any(), any());
        verify(deliveryRepository).markStatus(eq(EVENT_ID), eq(FOLLOWER_EMAIL),
                eq(DeliveryStatus.SENT), any(LocalDateTime.class));
    }

    // Повторная доставка уже обработанного события: все строки SENT,
    // PENDING-строк нет — писем не будет.
    @Test
    void duplicateDeliveryIsSkipped() {
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(1L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of());
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
        verify(deliveryRepository, never()).markStatus(any(), any(), any(), any());
    }

    // Подписчик, присоединившийся уже после поста, письма о старом посте
    // не получает: строки создаются только при первой обработке события.
    @Test
    void rowsAreNotCreatedForLateSubscribers() {
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(1L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of());
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL, "late@example.com"));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(deliveryRepository, never()).insertIgnore(any(), any());
        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // Событие без eventId (старый формат до outbox) больше не поддерживается:
    // отклоняется целиком — ни строк доставки, ни писем.
    @Test
    void nullEventIdSkipsMailing() {
        postDto.setEventId(null);

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(deliveryRepository, never()).insertIgnore(any(), any());
        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // Пустые/blank email подписчиков отфильтровываются — писем нет.
    @Test
    void blankEmailsAreFilteredOut() {
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of("   ", ""));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
        verify(deliveryRepository, never()).insertIgnore(any(), any());
    }

    // Список подписчиков null (автора нет в БД) — это «нет подписчиков»,
    // а не ошибка: писем нет, строк доставки тоже.
    @Test
    void nullFollowerListIsTreatedAsNoSubscribers() {
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(null);

        Assertions.assertDoesNotThrow(() -> postService.notifySubscribersAboutPost(AUTHOR_ID, postDto));

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
        verify(deliveryRepository, never()).insertIgnore(any(), any());
    }

    // Сбой выборки адресатов уходит наружу: Kafka-ретрай повторит событие
    // целиком.
    @Test
    void fetchFailurePropagatesForRetry() {
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenThrow(new DataRetrievalFailureException("БД недоступна!"));

        Assertions.assertThrows(DataRetrievalFailureException.class,
                () -> postService.notifySubscribersAboutPost(AUTHOR_ID, postDto));

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    // Тема письма строится из данных пользователя: CR/LF из description
    // вырезаются — header-injection через тему невозможен.
    @Test
    void mailSubjectIsSanitizedAgainstHeaderInjection() {
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(0L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of(pending(FOLLOWER_EMAIL)));
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));
        postDto.setDescription("Description\r\nBcc: victim@example.com");

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(mailCaptor.capture());
        // getSubject() помечен в Spring как @Nullable (тема может не быть
        // задана), поэтому сначала проверяем, что тема есть.
        String subject = mailCaptor.getValue().getSubject();
        Assertions.assertNotNull(subject, "Письмо должно содержать тему");
        Assertions.assertFalse(subject.contains("\r"),
                "Тема не должна содержать CR: " + subject);
        Assertions.assertFalse(subject.contains("\n"),
                "Тема не должна содержать LF: " + subject);
        // Точная тема: перевод строки схлопывается в один пробел, текст
        // описания сохраняется. Сравнение целиком, а не contains: иначе
        // тест прошёл бы и при склейке «DescriptionBcc: ...».
        Assertions.assertEquals("Заголовок: Description Bcc: victim@example.com", subject);
    }

    // Описание отсутствует — в теме не должно быть «null».
    @Test
    void nullDescriptionFallsBackToBezOpisaniya() {
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(0L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of(pending(FOLLOWER_EMAIL)));
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(List.of(FOLLOWER_EMAIL));
        postDto.setDescription(null);

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(mailCaptor.capture());
        Assertions.assertEquals("Заголовок: без описания", mailCaptor.getValue().getSubject());
    }

    // Значение null в списке подписчиков отбрасывается: письмо уходит только
    // реальному адресату.
    @Test
    void nullFollowerEmailIsSkipped() {
        when(deliveryRepository.countByEventId(EVENT_ID)).thenReturn(0L);
        when(deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(EVENT_ID, DeliveryStatus.PENDING))
                .thenReturn(List.of(pending("x@y.z")));
        when(userRepository.findFollowerEmails(AUTHOR_ID)).thenReturn(Arrays.asList(null, "x@y.z"));

        postService.notifySubscribersAboutPost(AUTHOR_ID, postDto);

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, times(1)).send(mailCaptor.capture());
        // getTo() помечен в Spring как @Nullable (получателей может не быть),
        // поэтому сначала проверяем, что адресат есть.
        String[] recipients = mailCaptor.getValue().getTo();
        Assertions.assertNotNull(recipients, "Письмо должно содержать получателя");
        Assertions.assertEquals(1, recipients.length);
        Assertions.assertEquals("x@y.z", recipients[0]);
    }
}
