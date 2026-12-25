package com.utochkin.kafkaconsumerforsma.services.impl;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import com.utochkin.kafkaconsumerforsma.exceptions.NotificationDeliveryException;
import com.utochkin.kafkaconsumerforsma.models.DeliveryStatus;
import com.utochkin.kafkaconsumerforsma.models.NotificationDelivery;
import com.utochkin.kafkaconsumerforsma.repositories.NotificationDeliveryRepository;
import com.utochkin.kafkaconsumerforsma.repositories.UserRepository;
import com.utochkin.kafkaconsumerforsma.services.interfaces.PostService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Сервис уведомлений consumer'а: рассылает письма подписчикам автора
 * о новом посте.
 * <p>
 * Идемпотентность держится на строках доставки (notification_deliveries):
 * строка на пару (событие, подписчик) создаётся ДО отправки письма со
 * статусом PENDING и переводится в SENT после успешной отправки.
 * <p>
 * Отсюда порядок «строка -&gt; письмо -&gt; отметка SENT»:
 * - упавшее письмо не теряется — строка остаётся PENDING, и повтор
 *   обработки события (Kafka-ретрай) отправит его заново;
 * - уже доставленное письмо не дублируется — строка SENT пропускается;
 * - исключение наружу (NotificationDeliveryException) заставляет Kafka
 *   повторить запись: иначе недоставленные письма остались бы в PENDING
 *   навсегда.
 * <p>
 * <h2>Что происходит, когда письмо не отправилось (подробно)</h2>
 * <p>
 * 1. Сервис не бросает исключение сразу при сбое SMTP: письма остальным
 *    адресатам ещё не отправлены, и останавливать рассылку из-за одного
 *    адресата незачем. Сбой по каждому адресату ловится отдельно, адресат
 *    попадает в список failed, а его строка доставки остаётся PENDING.
 * 2. После обхода, если список failed не пуст, сервис бросает
 *    NotificationDeliveryException наружу — из метода слушателя
 *    (PostNotificationListener) исключение не перехватывается. Это сигнал
 *    контейнеру Kafka: обработка записи считается проваленной.
 * 3. Обработку ошибок берёт на себя DefaultErrorHandler (см. KafkaConfigConsumer):
 *    он делает «seek» потребителя на смещение упавшей записи и после паузы
 *    backoff'а отдаёт ту же запись в тот же метод слушателя. Брокер при этом
 *    ничего не знает: запись лежит в логе топика, а consumer читает её
 *    повторно сам (никакого «специального» сообщения от брокера нет).
 * 4. Повтор обрабатывает то же событие, поэтому сервис снова берёт строки
 *    доставки и отправляет ТОЛЬКО те, что ещё PENDING. Уже доставленные
 *    (SENT) пропускаются — у успешных адресатов повторных писем не будет.
 *    Точность повтора — до адресата, а не до события.
 * 5. Попыток всего 4 (исходная + 3 повтора), паузы 1с -&gt; 2с -&gt; 4с. После
 *    исчерпания попыток запись публикуется в DLT (topic-notification-user.DLT)
 *    и её смещение фиксируется — запись больше не повторяется.
 * 6. Пока батч не обработан без ошибок, смещение не фиксируется
 *    (auto.commit выключен, ack-mode BATCH): если процесс упал или был
 *    перезапущен, Kafka отдаст записи заново с последнего зафиксированного
 *    смещения — это вторая, «холодная» страховка поверх ретраев.
 * <p>
 * Известное ограничение: если процесс упал между отправкой письма и
 * отметкой SENT, при повторе письмо уйдёт адресату второй раз. Окно
 * между SMTP и одной UPDATE-командой — миллисекунды, но исключить его
 * без транзакционного SMTP нельзя. Потеря письма при этом исключена.
 */
@Service
@Slf4j
public class PostServiceImpl implements PostService {

    private final UserRepository userRepository;
    private final NotificationDeliveryRepository deliveryRepository;
    private final JavaMailSender javaMailSender;
    private final TransactionTemplate transactionTemplate;
    private final String from;

    // Зависимости сервиса: репозитории пользователей и доставок, отправщик писем
    // и шаблон транзакции (SMTP-отправка не должна держать транзакцию БД).
    public PostServiceImpl(UserRepository userRepository,
                            NotificationDeliveryRepository deliveryRepository,
                            JavaMailSender javaMailSender,
                            TransactionTemplate transactionTemplate,
                            @Value("${spring.mail.username}") String from) {
        this.userRepository = userRepository;
        this.deliveryRepository = deliveryRepository;
        this.javaMailSender = javaMailSender;
        this.transactionTemplate = transactionTemplate;
        this.from = from;
    }

    // Рассылает уведомление о новом посте подписчикам автора. Повторная доставка
    // того же события (Kafka at-least-once: ребаланс группы, ретрай релея) не
    // приводит к второму письму: строки доставки уже помечены SENT и пропускаются.
    // Сбой доставки на один email не мешает остальным, но заставляет Kafka
    // повторить событие — и при повторе письмо уйдёт только этому адресату.
    @Override
    public void notifySubscribersAboutPost(Long authorId, PostCreatedOrChangeEvent event) {
        // Событие обязано иметь eventId (старый формат без eventId из
        // producer'а до outbox больше не поддерживается).
        if (event.getEventId() == null) {
            log.warn("Событие поста без eventId (старый формат) пропущено, authorId = {}", authorId);
            return;
        }
        String eventId = event.getEventId();

        // Подписчики читаются в короткой транзакции; SMTP-отправка идёт
        // после неё и не держит соединение БД на время рассылки.
        //
        // Null из репозитория трактуется как «подписчиков нет»: это мягкая
        // ситуация, рассылке просто нечего делать.
        List<String> followers = transactionTemplate.execute(status -> userRepository.findFollowerEmails(authorId));
        if (followers == null) {
            followers = List.of();
        }
        List<String> recipients = followers.stream()
                .map(email -> email == null ? "" : email.trim())
                .filter(email -> !email.isEmpty())
                .distinct()
                .toList();
        if (recipients.isEmpty()) {
            log.info("У пользователя id = {} нет подписчиков с email, уведомление пропущено", authorId);
            return;
        }

        // Строки доставки создаются один раз — при ПЕРВОЙ обработке
        // события. Повторная доставка не создаёт строк заново, иначе
        // подписчик, присоединившийся уже после поста, получил бы письмо
        // о старом посте.
        transactionTemplate.execute(status -> {
            if (deliveryRepository.countByEventId(eventId) == 0) {
                for (String recipient : recipients) {
                    // insertIgnore возвращает 1, если строку создали мы, и 0 —
                    // если такая строка уже есть (письмо уже отправлялось).
                    // Ноль — нормальное состояние при гонке двух обработчиков
                    // одного события, поэтому это не ошибка, а debug-запись.
                    int created = deliveryRepository.insertIgnore(eventId, recipient);
                    if (created == 0) {
                        log.debug("Строка доставки ({}, {}) уже существует: повторное создание пропущено", eventId, recipient);
                    }
                }
            }
            return null;
        });

        // Отправляются только те строки, что ещё PENDING: SENT — уже ушло.
        // Именно этот список делает повтор обработки события безопасным:
        // при повторе Kafka принесёт то же событие, а письма получат только
        // те, кому оно ещё не дошло.
        //
        // Здесь null — признак сбоя запроса, а не «нечего отправлять»:
        // пустой список — это уже нормальный случай, он проверяется ниже.
        // Поэтому проверка строгая (requireNonNull), иначе сломанный запрос
        // молча превратился бы в «писем не нужно» — и письма пропали бы.
        List<NotificationDelivery> pending = Objects.requireNonNull(
                transactionTemplate.execute(status ->
                        deliveryRepository.findByEventIdAndStatusOrderByCreatedAtAsc(eventId, DeliveryStatus.PENDING)),
                "Запрос незакрытых строк доставки вернул null");
        if (pending.isEmpty()) {
            log.info("Событие {} уже доставлено всем подписчикам, повторная доставка пропущена", eventId);
            return;
        }

        List<String> failed = new ArrayList<>();
        for (NotificationDelivery delivery : pending) {
            // Адресат лежит во встроенном ключе строки доставки.
            String recipient = delivery.getId().getRecipient();
            try {
                sendMail(recipient, event);
                // Отметка «доставлено» — только после того, как письмо
                // ушло в SMTP.
                //
                // TransactionTemplate.execute() помечен в Spring @Nullable,
                // поэтому число распаковываем через requireNonNull: лямбда
                // возвращает int (не null), а requireNonNull фиксирует
                // контракт и снимает предупреждение IDEA о возможном NPE.
                int marked = Objects.requireNonNull(
                        transactionTemplate.execute(status -> deliveryRepository.markStatus(
                                eventId, recipient, DeliveryStatus.SENT, LocalDateTime.now())),
                        "Отметка «доставлено» вернула null");
                // Ноль обновлённых строк — строка доставки уже не PENDING
                // (письмо отмечено другим обработчиком или убрано): письмо
                // ушло, но состояние изменилось не нами.
                if (marked == 0) {
                    log.warn("Отметка «доставлено» не применилась для ({}, {}): строка уже не PENDING", eventId, recipient);
                }
            } catch (MailException e) {
                // Строка остаётся PENDING: письмо к этому адресату ещё не
                // доставлено и будет отправлено повторно — при повторной
                // обработке события (Kafka-ретрай) адресат снова попадёт
                // в список незакрытых строк.
                failed.add(recipient);
                log.error("Не удалось отправить уведомление на {}: {}", recipient, e.getMessage());
            }
        }

        if (!failed.isEmpty()) {
            // Ошибка наружу: обработка записи считается проваленной, и
            // DefaultErrorHandler (см. KafkaConfigConsumer) повторит её —
            // с seek на смещение упавшей записи и паузой backoff'а.
            // Брокер в этом не участвует: запись просто лежит в логе
            // топика, а consumer читает её повторно сам.
            //
            // При повторе письма уйдут ТОЛЬКО незакрытым адресатам: строки
            // SENT (уже доставленные) пропускаются. Исключение бросается
            // после обхода, а не сразу: письма успешным адресатам уже
            // ушли, и останавливать рассылку из-за одного адресата незачем.
            throw new NotificationDeliveryException(
                    "Не удалось доставить уведомление о посте " + eventId + " адресатам: " + failed.size());
        }
        log.info("Уведомление о новом посте для подписчиков пользователя id = {}, адресатов: {}",
                authorId, pending.size());
    }

    // Письмо подписчику: тема строится из пользовательских данных, sanitize
    // вырезает CR/LF, чтобы исключить header-injection.
    private void sendMail(String email, PostCreatedOrChangeEvent event) {
        SimpleMailMessage mailMessage = new SimpleMailMessage();
        mailMessage.setFrom(from);
        mailMessage.setTo(email);
        mailMessage.setSubject("Заголовок: " + sanitize(event.getDescription()));
        mailMessage.setText("Новое сообщение по подписке. " +
                System.lineSeparator() + "Сообщение: " + event.getMessage() +
                System.lineSeparator() + "Ссылка на картинку: " + nullSafe(event.getImageLink())
                + System.lineSeparator() + "Дата публикации: " +
                (event.getCreatedAt() != null
                        ? event.getCreatedAt().toString().replace("T", " ")
                        : "неизвестна"));
        javaMailSender.send(mailMessage);
    }

    // Переводы строк CR/LF вырезаются из темы: она строится из пользовательских
    // данных, а перевод строки в заголовке письма — header-injection. Подряд идущие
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
