package com.utochkin.kafkaconsumerforsma.services.impl;

import com.utochkin.common.dto.PostCreatedEvent;
import com.utochkin.kafkaconsumerforsma.repositories.ProcessedMessageRepository;
import com.utochkin.kafkaconsumerforsma.repositories.UserRepository;
import com.utochkin.kafkaconsumerforsma.services.interfaces.PostService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;

/**
 * Сервис уведомлений consumer'а: рассылает письма подписчикам автора о
 * новом посте. Идемпотентен по eventId из outbox — см. insertIgnore
 * в ProcessedMessageRepository.
 */
@Service
@Slf4j
public class PostServiceImpl implements PostService {

    private final UserRepository userRepository;
    private final ProcessedMessageRepository processedMessageRepository;
    private final JavaMailSender javaMailSender;
    private final TransactionTemplate transactionTemplate;
    private final String from;

    public PostServiceImpl(UserRepository userRepository,
                           ProcessedMessageRepository processedMessageRepository,
                           JavaMailSender javaMailSender,
                           TransactionTemplate transactionTemplate,
                           @Value("${spring.mail.username}") String from) {
        this.userRepository = userRepository;
        this.processedMessageRepository = processedMessageRepository;
        this.javaMailSender = javaMailSender;
        this.transactionTemplate = transactionTemplate;
        this.from = from;
    }

    /**
     * Рассылает уведомление о новом посте подписчикам автора.
     * Идемпотентно: повторная доставка того же события (Kafka at-least-once —
     * ребаланс группы, ретрай релея) распознаётся по eventId и пропускается.
     * Каждый адресат изолирован: сбой доставки на один email логируется
     * и пропускается, остальные подписчики всё равно получают письмо.
     *
     * Транзакция закрывает только пометку дедупа и выборку адресатов —
     * SMTP-отправка идёт после её завершения и не держит соединение БД
     * на время рассылки. Сбой выборки откатывает маркер вместе с
     * транзакцией: Kafka-ретрай повторит событие с нуля.
     */
    @Override
    public void notifySubscribersAboutPost(Long authorId, PostCreatedEvent event) {
        // Событие обязано иметь eventId (старый формат без eventId из
        // producer'а до outbox больше не поддерживается).
        if (event.getEventId() == null) {
            log.warn("Событие поста без eventId (старый формат) пропущено, authorId = {}", authorId);
            return;
        }
        // Пометка дедупа + адресаты в одной короткой транзакции:
        // дубль уже обработанного события вернёт Optional.empty().
        Optional<List<String>> subscribers = transactionTemplate.execute(status -> {
            if (processedMessageRepository.insertIgnore(event.getEventId()) == 0) {
                return Optional.empty();
            }
            return Optional.of(userRepository.findFollowerEmails(authorId));
        });
        if (subscribers.isEmpty()) {
            log.info("Дубликат уведомления о посте пропущен, eventId = {}", event.getEventId());
            return;
        }
        List<String> emails = subscribers.get().stream()
                .map(email -> email == null ? "" : email.trim())
                .filter(email -> !email.isEmpty())
                .toList();
        if (emails.isEmpty()) {
            log.info("У пользователя id = {} нет подписчиков с email, уведомление пропущено", authorId);
            return;
        }
        log.info("Уведомление о новом посте для подписчиков пользователя id = {}, адресатов: {}", authorId, emails.size());
        postEmailFollowersOfUser(emails, event);
    }

    // Рассылка best-effort: идёт после коммита маркера, SMTP — вне
    // транзакции; сбой одного адресата логируется и не мешает остальным.
    private void postEmailFollowersOfUser(List<String> emails, PostCreatedEvent event) {
        for (String email : emails) {
            try {
                SimpleMailMessage mailMessage = new SimpleMailMessage();
                mailMessage.setFrom(from);
                mailMessage.setTo(email);
                // Тема письма строится из пользовательских данных: sanitize
                // вырезает CR/LF, чтобы исключить header-injection.
                mailMessage.setSubject("Заголовок: " + sanitize(event.getDescription()));
                mailMessage.setText("Новое сообщение по подписке. " +
                        System.lineSeparator() + "Сообщение: " + event.getMessage() +
                        System.lineSeparator() + "Ссылка на картинку: " + nullSafe(event.getImageLink())
                        + System.lineSeparator() + "Дата публикации: " +
                        (event.getCreatedAt() != null
                                ? event.getCreatedAt().toString().replace("T", " ")
                                : "неизвестна"));
                javaMailSender.send(mailMessage);
            } catch (MailException e) {
                log.error("Не удалось отправить уведомление на {}: {}", email, e.getMessage());
            }
        }
    }

    // CR/LF вырезаются из темы: она строится из пользовательских данных,
    // перевод строки в заголовке письма — header-injection. Подряд идущие
    // переводы строк схлопываются в ОДИН пробел, иначе «\r\n» дал бы в
    // теме два пробела подряд.
    private String sanitize(String value) {
        return value != null ? value.replaceAll("[\\r\\n]+", " ") : "без описания";
    }

    // Подстановка для null-полей события, чтобы текст письма не содержал «null».
    private String nullSafe(String value) {
        return value != null ? value : "нет картинки";
    }
}
