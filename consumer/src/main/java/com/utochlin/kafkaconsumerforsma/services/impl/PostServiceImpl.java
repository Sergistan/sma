package com.utochlin.kafkaconsumerforsma.services.impl;


import com.utochkin.common.dto.PostDto;
import com.utochlin.kafkaconsumerforsma.exceptions.UserNotFoundException;
import com.utochlin.kafkaconsumerforsma.models.ProcessedMessage;
import com.utochlin.kafkaconsumerforsma.models.User;
import com.utochlin.kafkaconsumerforsma.repositories.ProcessedMessageRepository;
import com.utochlin.kafkaconsumerforsma.repositories.UserRepository;
import com.utochlin.kafkaconsumerforsma.services.interfaces.PostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Сервис уведомлений consumer'а: рассылает письма подписчикам автора о
 * новом посте. Идемпотентен по eventId из outbox (см. tryMarkProcessed).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PostServiceImpl implements PostService {

    @Value("${spring.mail.username}")
    private String from;

    private final UserRepository userRepository;
    private final ProcessedMessageRepository processedMessageRepository;
    private final JavaMailSender javaMailSender;

    /**
     * Рассылает уведомление о новом посте подписчикам автора.
     * Идемпотентно: повторная доставка того же события (Kafka at-least-once —
     * ребаланс, ретрай релея) распознаётся по eventId и пропускается.
     * Каждый адресат изолирован: сбой доставки на один email логируется
     * и пропускается, остальные подписчики всё равно получают письмо.
     */
    @Override
    @Transactional
    public void notifySubscribersAboutPost(Long authorId, PostDto postDto) {
        // Событие обязано иметь eventId (старый формат без eventId из
        // producer'а до outbox больше не поддерживается).
        if (postDto.getEventId() == null) {
            log.warn("Post event without eventId (old format) skipped, authorId = {}", authorId);
            return;
        }
        if (!tryMarkProcessed(postDto.getEventId())) {
            log.info("Duplicate post notification skipped, eventId = {}", postDto.getEventId());
            return;
        }
        log.info("New post notification for subscribers of user id = {}", authorId);

        Set<User> followers = listFollowersOfUser(authorId);
        if (followers.isEmpty()) {
            log.info("User id = {} has no followers, notification skipped", authorId);
            return;
        }
        List<String> emails = followers.stream()
                .map(User::getEmail)
                .filter(email -> email != null && !email.isBlank())
                .toList();
        if (emails.isEmpty()) {
            log.info("Followers of user id = {} have no emails, notification skipped", authorId);
            return;
        }
        postEmailFollowersOfUser(emails, postDto);
    }

    // Атомарная пометка «событие обработано»: маркер пишется в этой же
    // транзакции, конкурентный дубль падает на PK и возвращает false.
    // Если рассылка упала раньше коммита — маркер откатится и ретрай
    // повторит письма; письма идут best-effort (SMTP вне транзакции).
    private boolean tryMarkProcessed(String eventId) {
        try {
            processedMessageRepository.saveAndFlush(new ProcessedMessage(eventId, LocalDateTime.now()));
            return true;
        } catch (DataIntegrityViolationException e) {
            return false;
        }
    }

    @Transactional(readOnly = true)
    public Set<User> listFollowersOfUser(Long userId) {
        User user = userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
        return user.getFollowers();
    }

    public void postEmailFollowersOfUser(List<String> emails, PostDto postDto) {
        for (String email : emails) {
            try {
                SimpleMailMessage mailMessage = new SimpleMailMessage();
                mailMessage.setFrom(from);
                mailMessage.setTo(email);
                // Тема письма строится из пользовательских данных: sanitize
                // вырезает CR/LF, чтобы исключить header-injection.
                mailMessage.setSubject("Заголовок: " + sanitize(postDto.getDescription()));
                mailMessage.setText("Новое сообщение по подписке. " +
                        System.lineSeparator() + "Сообщение: " + postDto.getMessage() +
                        System.lineSeparator() + "Ссылка на картинку: " + nullSafe(postDto.getImageLink())
                        + System.lineSeparator() + "Дата публикации: " +
                        (postDto.getCreatedAt() != null
                                ? postDto.getCreatedAt().toString().replace("T", " ")
                                : "неизвестна"));
                javaMailSender.send(mailMessage);
            } catch (MailException e) {
                log.error("Failed to send notification to {}: {}", email, e.getMessage());
            }
        }
    }

    private String sanitize(String value) {
        return value != null ? value.replaceAll("[\r\n]", " ") : "без описания";
    }

    private String nullSafe(String value) {
        return value != null ? value : "нет картинки";
    }
}
