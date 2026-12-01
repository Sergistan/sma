package com.utochlin.kafkaconsumerforsma;

import com.utochlin.kafkaconsumerforsma.utils.BaseSpringTestFull;
import org.junit.jupiter.api.Test;

/**
 * Смоук-тест контекста consumer'а: все бины, конфигурация Kafka, БД и mail
 * должны собираться без ошибок. Наследуется от BaseSpringTestFull, чтобы
 * подниматься на testcontainers (Kafka + Postgres из профиля it), а не на
 * локальные сервисы разработчика — иначе тест зелёный только на его машине
 * и падает в Jenkins.
 */
class KafkaConsumerForSmaApplicationTests extends BaseSpringTestFull {

    // Пустой тест: достаточно факта успешного старта контекста Spring.
    @Test
    void contextLoads() {
    }

}
