package com.utochkin.kafkaconsumerforsma.config;

import com.utochkin.common.dto.PostCreatedEvent;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.LongDeserializer;
import org.apache.kafka.common.serialization.LongSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.ExponentialBackOff;

import java.util.HashMap;
import java.util.Map;

/**
 * Конфигурация потребителя Kafka.
 * «Ядовитые» записи (ошибка десериализации) не ретраятся — повторный разбор
 * бессмыслен, они сразу публикуются в DLT-топик (topic-notification-user.DLT);
 * ошибки бизнес-логики повторяются с нарастающей задержкой и только после
 * исчерпания попыток попадают туда же. Ни то, ни другое не останавливает
 * слушатель.
 */
@Configuration
public class KafkaConfigConsumer {

    private final String bootstrapServers;
    private final String groupId;
    private final boolean autoStartup;
    private final int concurrency;

    public KafkaConfigConsumer(@Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
                               @Value("${spring.kafka.consumer.group-id}") String groupId,
                               // Позволяет отключать автостарт контейнера слушателя (используется в
                               // интеграционных тестах, чтобы сообщения не потреблялись до готовности).
                               @Value("${sma.kafka.listener.auto-startup:true}") boolean autoStartup,
                               // 1 по умолчанию (простота, строгий порядок). Можно поднять до числа
                               // партиций: дедуп insertIgnore корректен при конкурентной обработке,
                               // письма — I/O-bound и распараллеливаются.
                               @Value("${sma.kafka.listener.concurrency:1}") int concurrency) {
        this.bootstrapServers = bootstrapServers;
        this.groupId = groupId;
        this.autoStartup = autoStartup;
        this.concurrency = concurrency;
    }

    /**
     * Фабрика потребителей группы {@code sma-consumer-group}: ключ — Long
     * (id автора из outbox), значение — PostCreatedEvent из общего модуля
     * common. Настройки: earliest, чтобы новая группа не пропускала
     * накопленный backlog; ErrorHandlingDeserializer вокруг JsonDeserializer,
     * чтобы «ядовитое» сообщение (битый JSON) стало сбойной записью для
     * retry/DLT, а не бесконечным циклом поллинга; заголовки типов
     * игнорируются — тип значения зафиксирован VALUE_DEFAULT_TYPE на
     * общий класс PostCreatedEvent, рефлексия по FQCN из заголовков не
     * нужна, поэтому TRUSTED_PACKAGES здесь не требуется.
     */
    @Bean
    public ConsumerFactory<Long, PostCreatedEvent> consumerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, LongDeserializer.class);
        props.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JsonDeserializer.class);
        props.put(JsonDeserializer.VALUE_DEFAULT_TYPE, PostCreatedEvent.class.getName());
        props.put(JsonDeserializer.USE_TYPE_INFO_HEADERS, false);
        return new DefaultKafkaConsumerFactory<>(props);
    }

    /**
     * Продюсер только для публикации в DLT: consumer не публикует
     * бизнес-события, отдельная фабрика изолирует его от будущих
     * продюсерских настроек (acks, idempotence) основной шины.
     */
    @Bean
    public ProducerFactory<Long, PostCreatedEvent> dltProducerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, LongSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        return new DefaultKafkaProducerFactory<>(props);
    }

    /**
     * Обёртка над DLT-продюсером: DeadLetterPublishingRecoverer отправляет
     * через неё записи, не обработанные после ретраев.
     */
    @Bean
    public KafkaTemplate<Long, PostCreatedEvent> dltKafkaTemplate(ProducerFactory<Long, PostCreatedEvent> dltProducerFactory) {
        return new KafkaTemplate<>(dltProducerFactory);
    }

    /**
     * Фабрика контейнеров @KafkaListener: сводит потребитель, DLT-шаблон
     * и политику ошибок. Ошибки бизнес-логики повторяются 4 попытки
     * (исходная + 3 повтора) с паузами 1с → 2с → 4с (потолок 10с), после
     * последней неудачи recoverer кладёт запись в topic.DLT — ретраи не
     * крутятся вечно. «Ядовитые» записи (сбой десериализации)
     * восстанавливаются сразу, без ретраев: повторный разбор бессмыслен. verifyPartition: DLT-топик создаётся
     * Kafka автоматически с числом партиций по умолчанию, а recoverer по
     * умолчанию публикует в ту же партицию, что и исходная запись — для
     * записи из партиции 2 при DLT с одной партицией send упал бы; проверка
     * откатывается на партицию, выбранную самим Kafka.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<Long, PostCreatedEvent> kafkaListenerContainerFactory(
            ConsumerFactory<Long, PostCreatedEvent> consumerFactory,
            KafkaTemplate<Long, PostCreatedEvent> dltKafkaTemplate) {
        ConcurrentKafkaListenerContainerFactory<Long, PostCreatedEvent> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setAutoStartup(autoStartup);
        factory.setConcurrency(concurrency);

        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(dltKafkaTemplate);
        recoverer.setVerifyPartition(true);
        ExponentialBackOff backOff = new ExponentialBackOff(1000L, 2.0);
        backOff.setMaxInterval(10000L);
        // maxAttempts — число ПОВТОРОВ после исходной попытки: 3 повтора
        // дают суммарно 4 попытки с паузами 1с → 2с → 4с (зафиксировано
        // тестом listenerFailureIsRetriedFourTimesThenDlt).
        backOff.setMaxAttempts(3);
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }
}
