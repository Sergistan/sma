package com.utochkin.kafkaconsumerforsma.config;

import com.utochkin.common.dto.PostCreatedOrChangeEvent;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.LongDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.util.backoff.ExponentialBackOff;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Конфигурация потребителя Kafka.
 * <p>
 * «Ядовитые» записи (ошибка десериализации) не ретраятся — повторный разбор
 * бессмыслен, они сразу публикуются в DLT-топик (topic-notification-user.DLT);
 * ошибки бизнес-логики повторяются с нарастающей задержкой и только после
 * исчерпания попыток попадают туда же. Ни то, ни другое не останавливает
 * слушатель.
 * <p>
 * Публикация в DLT сама по себе не может «успешно» провалиться: если
 * отправка в DLT не удалась, recoverer бросает исключение, и запись
 * остаётся в очереди (смещение не фиксируется) — она не теряется, а будет
 * обработана повторно.
 */
@Configuration
public class KafkaConfigConsumer {

    private final String bootstrapServers;
    private final String groupId;
    private final boolean autoStartup;
    private final int concurrency;
    // Топик уведомлений: нужен, чтобы объявить DLT-топик с тем же именем
    // и числом партиций, что и исходный.
    private final String topic;

    // Настройки потребителя приходят из конфигурации: адреса брокера и group.id
    // обязаны совпадать с producer'ом, иначе consumer читает «чужой» топик.
    public KafkaConfigConsumer(@Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
                               @Value("${spring.kafka.consumer.group-id}") String groupId,
                               // Позволяет отключать автостарт контейнера слушателя (используется в
                               // интеграционных тестах, чтобы сообщения не потреблялись до готовности).
                               @Value("${sma.kafka.listener.auto-startup:true}") boolean autoStartup,
                               // По умолчанию 1 (простота, строгий порядок). Можно поднять до числа
                               // партиций: дедуп по паре (событие, подписчик) корректен при
                               // конкурентной обработке, письма — I/O-bound и распараллеливаются.
                               @Value("${sma.kafka.listener.concurrency:1}") int concurrency,
                               @Value("${sma.kafka.topic-notification-user}") String topic) {
        this.bootstrapServers = bootstrapServers;
        this.groupId = groupId;
        this.autoStartup = autoStartup;
        this.concurrency = concurrency;
        this.topic = topic;
    }

    // Фабрика потребителей группы sma-consumer-group: ключ — Long (id автора
    // из outbox), значение — PostCreatedOrChangeEvent из общего модуля common.
    // Настройка earliest нужна, чтобы новая группа не пропускала накопленный
    // backlog, а ErrorHandlingDeserializer вокруг JsonDeserializer превращает
    // «ядовитое» сообщение (битый JSON) в сбойную запись для retry/DLT, а не
    // в бесконечный цикл поллинга.
    // Тип значения зафиксирован VALUE_DEFAULT_TYPE (PostCreatedOrChangeEvent), поэтому
    // заголовки типов не нужны и TRUSTED_PACKAGES не требуется.
    // Автокоммит (auto.commit) выключен явно: смещения фиксирует контейнер после
    // успешной обработки (ack-mode BATCH), иначе при падении между обработкой и
    // фиксацией смещения запись была бы потеряна.
    @Bean
    public ConsumerFactory<Long, PostCreatedOrChangeEvent> consumerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, LongDeserializer.class);
        props.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JsonDeserializer.class);
        props.put(JsonDeserializer.VALUE_DEFAULT_TYPE, PostCreatedOrChangeEvent.class.getName());
        props.put(JsonDeserializer.USE_TYPE_INFO_HEADERS, false);
        return new DefaultKafkaConsumerFactory<>(props);
    }

    // Продюсер только для публикации в DLT: consumer не публикует бизнес-события,
    // отдельная фабрика изолирует его от будущих продюсерских настроек основной
    // шины.
    // Настройки acks=all и идемпотентность: запись в DLT должна быть ДОСТАВЛЕНА,
    // а не просто «отправлена» — иначе при сбое брокера мы бы считали доставку
    // успешной и потеряли запись.
    // Сериализаторы свои (DltKeySerializer/DltValueSerializer): в DLT попадают
    // и «сырые» байты неразбираемой записи, и обычные объекты; стандартные
    // сериализаторы на байтах падали бы.
    @Bean
    public ProducerFactory<Object, Object> dltProducerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, DltKeySerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, DltValueSerializer.class);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, "true");
        return new DefaultKafkaProducerFactory<>(props);
    }

    // Объявляет DLT-топик: DeadLetterPublishingRecoverer публикует в
    // "<топик>.DLT" (суффикс по умолчанию), и без явного объявления его
    // создание зависело бы от auto.create.topics.enable на брокере. При
    // выключенном auto-create публикация в DLT падала бы, а recoverer с
    // failIfSendResultIsError=true не дал бы зафиксировать смещение — запись
    // застряла бы в бесконечном ретрае.
    //
    // Партиций столько же, сколько у исходного топика (3): recoverer с
    // verifyPartition=true публикует в ту же партицию, что и исходная запись.
    // Retention длиннее, чем у исходного топика (30 дней против 7): в DLT
    // попадают записи, которые уже не повторятся, — их разбирают вручную.
    @Bean
    public NewTopic dltTopic() {
        return TopicBuilder
                .name(topic + ".DLT")
                .partitions(3)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofDays(30).toMillis()))
                .build();
    }

    // Обёртка над DLT-продюсером: DeadLetterPublishingRecoverer отправляет через
    // неё записи, не обработанные после ретраев.
    @Bean
    public KafkaTemplate<Object, Object> dltKafkaTemplate(ProducerFactory<Object, Object> dltProducerFactory) {
        return new KafkaTemplate<>(dltProducerFactory);
    }

    // Фабрика контейнеров @KafkaListener: сводит потребителя, DLT-шаблон и
    // политику ошибок.
    //
    // <h2>Как обрабатывается сбой (DefaultErrorHandler)</h2>
    //
    // Ошибки бизнес-логики (например, SMTP не принял письмо — сервис бросил
    // NotificationDeliveryException) обрабатывает DefaultErrorHandler:
    // 1. Запись считается проваленной: обработчик бросает исключение из
    //    метода слушателя, и контейнер передаёт его обработчику ошибок.
    // 2. Обработчик НИЧЕГО не отправляет брокеру и не просит его о повторе:
    //    он делает «seek» — перематывает потребителя на смещение упавшей
    //    записи. Брокер про этот seek ничего не знает: запись как лежала в
    //    логе топика, так и лежит; consumer просто прочитает её снова.
    // 3. Через паузу backoff'а (1с → 2с → 4с, потолок 10с) запись приезжает
    //    в тот же метод слушателя. Повторяется сама запись (событие целиком);
    //    на уровне приложения повтор уточняется до адресата — сервис
    //    отправляет только те строки доставки, что ещё PENDING.
    // 4. Попыток всего 4 (исходная + 3 повтора): параметр maxAttempts у
    //    ExponentialBackOff — это число ПОВТОРОВ после исходной попытки.
    // 5. Когда попытки исчерпаны, recoverer публикует запись в DLT
    //    (topic-notification-user.DLT) — с заголовками kafka_dlt-*, по
    //    которым видно причину. Смещение после этого фиксируется, запись
    //    больше не повторяется.
    // 6. Пока батч не обработан без ошибок, смещение не фиксируется
    //    (auto.commit выключен, ack-mode BATCH): падение или перезапуск
    //    процесса приводит к тому, что Kafka отдаст записи заново с
    //    последнего зафиксированного смещения. Фиксирует смещение не
    //    брокер и не наш код, а контейнер Spring Kafka — после того, как
    //    весь батч из poll() обработан без исключений (подробнее — в
    //    комментарии у setAckMode ниже).
    //
    // «Ядовитые» записи (сбой десериализации) восстанавливаются сразу, без
    // ретраев: повторный разбор бессмыслен.
    // Проверка verifyPartition нужна, потому что DLT-топик создаётся Kafka
    // автоматически с числом партиций по умолчанию, а recoverer по умолчанию
    // публикует в ту же партицию, что и исходная запись — для записи из
    // партиции 2 при DLT с одной партицией send упал бы; проверка откатывается
    // на партицию, выбранную самим Kafka.
    // Флаг failIfSendResultIsError включён: если публикация в DLT не удалась,
    // recoverer бросает исключение — смещение не фиксируется и запись
    // остаётся в очереди. Так «тихой» потери записи не происходит; ценой
    // этого партиция, пока DLT недоступен, не двигается (в логах это видно).
    @Bean
    public ConcurrentKafkaListenerContainerFactory<Long, PostCreatedOrChangeEvent> kafkaListenerContainerFactory(
            ConsumerFactory<Long, PostCreatedOrChangeEvent> consumerFactory,
            KafkaTemplate<Object, Object> dltKafkaTemplate) {
        ConcurrentKafkaListenerContainerFactory<Long, PostCreatedOrChangeEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setAutoStartup(autoStartup);
        factory.setConcurrency(concurrency);
        // Смещения фиксирует контейнер после обработки батча: при падении
        // посреди батча записи батча будут обработаны повторно, зато ни одна
        // не пропадёт.
        //
        // Кто и когда фиксирует смещение — важно для понимания ретраев:
        // - фиксирует НЕ брокер и НЕ наш код, а фреймворк: контейнер
        //   (KafkaMessageListenerContainer$ListenerConsumer) делает это
        //   после того, как ВЕСЬ батч из poll() обработан без исключений
        //   (processCommits() -> commitIfNecessary() -> commitAsync());
        // - сам коммит — это запрос consumer-клиента (commitSync/commitAsync
        //   в org.apache.kafka.clients.consumer.KafkaConsumer): координатор
        //   группы записывает смещение во внутренний топик Kafka
        //   __consumer_offsets (он compacted);
        // - при auto.commit=false брокер не фиксирует смещения сам: иначе
        //   запись считалась бы «обработанной» ещё до того, как её
        //   обработали, и падение на середине батча привело бы к потере;
        // - если хоть одна запись в батче упала, смещение батча НЕ
        //   фиксируется: обработчик ошибок делает seek на упавшую запись, и
        //   она приедет снова; зафиксируется только то, что прошло;
        // - после публикации в DLT смещение фиксируется (recoverer отработал,
        //   запись больше не повторяется) — это делает
        //   commitOffsetsIfNeededAfterHandlingError();
        // - перезапуск процесса ничего не теряет: последнее зафиксированное
        //   смещение лежит в __consumer_offsets, и Kafka отдаст записи заново
        //   с него.
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.BATCH);

        // Публикация в DLT идёт через recoverer без отдельного ретрая:
        // если отправка не удалась, recoverer бросает исключение, и запись
        // остаётся в очереди (смещение не фиксируется) — «тихой» потери
        // записи не происходит. Ценой этого партиция, пока DLT
        // недоступен, не двигается (в логах это видно).
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(dltKafkaTemplate);
        recoverer.setVerifyPartition(true);
        // Не ждём ответа брокера бесконечно: 10 секунд — разумный предел,
        // после него публикация считается неудачной и запись остаётся в очереди.
        recoverer.setWaitForSendResultTimeout(Duration.ofSeconds(10));
        recoverer.setFailIfSendResultIsError(true);

        // Ретраи: 3 повтора после исходной попытки (всего 4 попытки) с
        // нарастающей паузой 1с → 2с → 4с (потолок 10с).
        ExponentialBackOff backOff = new ExponentialBackOff(1000L, 2.0);
        backOff.setMaxInterval(10000L);
        // Параметр maxAttempts — число ПОВТОРОВ после исходной попытки: 3 повтора
        // дают суммарно 4 попытки с паузами 1с → 2с → 4с (зафиксировано
        // тестом listenerFailureIsRetriedFourTimesThenDlt).
        backOff.setMaxAttempts(3);
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }
}
