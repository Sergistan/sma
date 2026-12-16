# [Pet-проект «Social Media API (SMA)»](https://github.com/Sergistan/sma)

## Описание

Social Media API — RESTful API социальной сети (Swagger UI, аутентификация — JWT): пользователь регистрируется и логинится, создаёт посты с картинками (хранятся в S3-хранилище RustFS), подписывается на авторов и собирает ленту активности, дружит и переписывается в приватных чатах (REST + WebSocket), получает письма о новых постах подписчиков на email.

Проект — состоит из трёх Gradle-модулей: **producer** (REST API + WebSocket, :8080), **consumer** (email-рассылка, :8081) и **common** (общий контракт `PostCreatedEvent`). Модули связаны только через Kafka; события публикуются паттерном Transactional Outbox и обрабатываются идемпотентно — «пост создан, а письмо потерялось» здесь невозможно в принципе.

### Схема проекта:

```mermaid
flowchart TB
    Client["Клиент<br/>Swagger UI, JWT Bearer"] --> PROD["producer :8080<br/>REST API, WebSocket-чат,<br/>JWT (access/refresh),<br/>кэш постов в Redis"]
    PROD --> PG[("PostgreSQL — общая БД сервисов<br/>users, posts, chats, messages,<br/>friends/followers,<br/>outbox_messages, processed_messages")]
    PROD --> R[("Redis<br/>кэш getPost (TTL 1 ч)")]
    PROD --> S3[("RustFS (S3)<br/>картинки постов<br/>(presigned-ссылки)")]
    PROD -->|"OutboxRelay: каждые 5 с,<br/>FOR UPDATE SKIP LOCKED"| KFK{{"Kafka<br/>topic-notification-user<br/>(3 партиции)"}}
    KFK -.->|"сбой после ретраев /<br/>«ядовитое» сообщение"| DLT["topic-notification-user.DLT<br/>мёртвая очередь"]
    KFK --> CONS["consumer :8081<br/>рассылка писем подписчикам,<br/>дедупликация по eventId"]
    CONS --> PG
    CONS --> MAIL["SMTP Яндекс"]

    subgraph INFRA["Инфраструктура (docker compose)"]
        ZK["Zookeeper :2181"] --- KFK
        KDROP["Kafdrop :9001<br/>UI для Kafka"] --- KFK
        PGA["pgAdmin :5050"]
    end
```

### Что передаётся по связям схемы (легенда)

| Связь | Что ходит |
|---|---|
| Client → producer | REST: register/login/refresh (permitAll), посты, дружба, чаты — с JWT; WebSocket `/ws` (STOMP): подписка `/chat/{chatId}` (только участникам), отправка `/app/chats/{chatId}/messages[/update\|/delete]`, персональные ошибки — `/user/queue/errors` — чат двух друзей |
| producer → PostgreSQL | общая БД: бизнес-данные + `outbox_messages` **в одной транзакции** |
| producer → Redis | кэш `getPost` (TTL 1 час — меньше срока presigned-ссылки) |
| producer → RustFS | upload/delete картинок; presigned-URL генерируется при каждой выдаче |
| OutboxRelay → Kafka | PostCreatedEvent (JSON), ключ — id автора, поле события `eventId` (UUID) |
| Kafka → consumer | `ConsumerRecord<Long, PostCreatedEvent>`; повторы доставки при ребалансе — дедуп по `eventId` |
| consumer → PostgreSQL | общая БД: `users`/`followers` (email'ы адресатов рассылки) + маркеры `processed_messages` (идемпотентность) |
| consumer → SMTP | письма подписчикам автора о новом посте |
| Kafka → DLT | «ядовитые» записи (ErrorHandlingDeserializer) — сразу; ошибки обработки — после ретраев (backoff) |

### Поток события о новом посте (Transactional Outbox)

```mermaid
sequenceDiagram
    participant C as Клиент
    participant P as producer
    participant DB as PostgreSQL
    participant R as OutboxRelay (@Scheduled)
    participant K as Kafka
    participant CO as consumer
    participant M as SMTP Яндекс
    C->>P: POST /api/v1/posts (+картинка)
    P->>DB: INSERT posts + INSERT outbox_messages (одна транзакция)
    P-->>C: 201 Created (PostResponse, eventId виден только consumer'у — в Kafka-событии)
    R->>DB: SELECT ... WHERE sent_at IS NULL FOR UPDATE SKIP LOCKED
    R->>K: send(topic, authorId, PostCreatedEvent)
    R->>DB: UPDATE sent_at = now()
    K->>CO: ConsumerRecord
    CO->>CO: eventId уже в processed_messages? -> skip (повтор доставки)
    CO->>M: письма подписчикам автора (сбой одного адресата не мешает остальным)
```

### Чат по WebSocket (STOMP, producer :8080)

Чат приватный, ровно на двоих друзей, создаётся и читается через REST (`POST /api/v1/chats`, `GET /api/v1/chats/{chatId}/messages`); живой обмен — по WebSocket (`/ws`, SockJS + STOMP). JWT передаётся в STOMP-заголовке CONNECT и проверяется `AuthChannelInterceptor` (refresh как access не пройдёт), отправитель берётся из Principal — подменить его из тела сообщения нельзя. Подписка `SUBSCRIBE /chat/{chatId}` проверяется `ChatSubscriptionInterceptor` по составу участников: посторонний не может даже читать чужой чат. Удалить/изменить сообщение может только его автор и только в том чате, в адрес которого пришла команда: `chatId` берётся из пути назначения, а не из тела фрейма (участие и принадлежность сообщения чату проверяются до любых изменений). Отказы (подписка или команда отклонена) приходят отправителю персонально в `/user/queue/errors` и показываются на странице — сообщения не «пропадают молча».

```mermaid
sequenceDiagram
    participant A as Пользователь A (start.html)
    participant B as Пользователь B (start.html)
    participant P as producer :8080
    participant DB as PostgreSQL

    Note over A,B: чат {chatId} уже создан через REST (только друзья, max 2 участника)
    A->>P: POST /api/v1/auth/login → accessToken
    A->>P: SockJS /ws + STOMP CONNECT (заголовок Authorization: Bearer accessToken)
    P->>P: AuthChannelInterceptor: валидация access-токена → Principal STOMP-сессии
    A->>P: SUBSCRIBE /chat/{chatId} (ChatSubscriptionInterceptor: только участники, иначе отказ в /user/queue/errors)
    B->>P: login + CONNECT + SUBSCRIBE /chat/{chatId} (те же шаги)
    A->>P: SEND /app/chats/{chatId}/messages {text}
    P->>DB: INSERT message (sender из Principal, проверка членства) + chat.lastMessage
    P-->>A: MESSAGE /chat/{chatId} (MessageResponse — эхо с серверным id)
    P-->>B: MESSAGE /chat/{chatId} (MessageResponse)
    B->>P: SEND /app/chats/{chatId}/messages/update | /messages/delete
    P->>DB: UPDATE | DELETE message (только автор и только сообщение этого чата)
    P-->>A: MESSAGE /chat/{chatId} (isUpdated / isDeleted)
    P-->>B: MESSAGE /chat/{chatId} (isUpdated / isDeleted)
```

### Чат между парой: выход и возврат

Между двумя пользователями существует **не более одного чата**. Правило держится на том, что выход из чата не удаляет связь пользователя с чатом, а помечает её статусом `LEFT` (таблица `users_chats`): строка участия остаётся, поэтому чат пары находится всегда (`ChatRepository.findCommonChat`) и повторное создание чата для той же пары возвращает существующий чат, а не создаёт второй.

| Действие | Результат |
|---|---|
| `DELETE /api/v1/chats/{chatId}/members` — выход | Связь остаётся со статусом `LEFT`: доступа к переписке нет, но чат и его история сохраняются |
| `POST /api/v1/chats/{chatId}/members` — возврат | Только тот, кто вышел из этого чата; посторонний (даже друг оставшегося) получает 403 |
| `POST /api/v1/chats` — создание | Если у пары уже есть чат, второй не создаётся: вышедший пользователь возвращается в существующий (тот же `chatId` и та же история) |
| `GET /api/v1/chats/my` — список своих чатов | Активные чаты и те, из которых пользователь вышел; в ответе статус участия (`ACTIVE`/`LEFT`) — по нему клиент знает, что показать: чат или кнопку «вернуться» |
| Выход обоих участников | Чат удаляется — пара свободна для нового чата |

### Работа чата

![Схема1](images/chat1.png)

![Схема2](images/chat2.png)

### Порты и контейнеры (сводная таблица по docker-compose.yaml)

| Компонент | Контейнер | Порт на хосте | Хранилище / примечание |
|---|---|---|---|
| producer | KafkaProducer-for-SMA | **8080** | REST API + Swagger UI + WebSocket; БД в postgres, кэш в Redis, картинки в RustFS |
| consumer | KafkaConsumer-for-SMA | **8081** | Kafka-листенер + SMTP-рассылка; группа `sma-consumer-group` |
| PostgreSQL | postgres | — (внутри сети :5432) | Общая БД producer и consumer; всю схему (включая `processed_messages`) создаёт Liquibase producer'а |
| pgAdmin | pgadmin | 5050 | Веб-UI для БД |
| Redis | redis | 6379 | Кэш постов (пароль из `.env`) |
| Kafka | kafka | 9092 (хост) / 29092 (сеть) | `topic-notification-user` + DLT, retention 7 дней |
| Kafdrop | kafdrop | 9001 | Веб-UI для Kafka (топики, сообщения, группы) |
| Zookeeper | zookeeper | 2181 | Координация Kafka-брокера |
| RustFS | rustfs | 9000 (API) / 9090 (консоль) | S3-хранилище картинок, бакет `images` из `.env`; веб-консоль — `http://localhost:9090/rustfs/console` |

---

## Быстрый старт: запуск всего проекта через Docker Compose

Весь стек (producer + consumer + PostgreSQL + Kafka + Redis + RustFS + UI) поднимается одной командой.

### Предварительные требования

- **Docker Desktop** (Windows с WSL2) или **Docker Engine + compose plugin** (Linux/macOS) — запущен;
- **6+ ГБ RAM** свободно для стека;
- свободные порты из таблицы выше (особенно 8080, 8081, 9092, 9000);
- для сборки из исходников — **JDK 17+** и Gradle Wrapper (`./gradlew`), для Jenkins-агента — JDK 21 (tool `Java21`).

### Шаг 1 — файл `.env`

В корне проекта создайте `.env` по шаблону ниже (значения — свои; файл игнорируется git и не покидает вашу машину):

```properties
POSTGRES_USERNAME=postgres
POSTGRES_PASSWORD=<пароль БД>
POSTGRES_DB_NAME=<имя БД>

JWT_SECRET=<секрет ≥ 32 байт, base64>

REDIS_HOST=redis
REDIS_HOST_FROM_LOCAL_UP=localhost  # подставить в REDIS_HOST при запуске приложения с хоста, вне docker
REDIS_PASSWORD=<пароль Redis>

RUSTFS_BUCKET=images
RUSTFS_URL=http://localhost:9000        # для запуска с хоста; в compose подменяется на http://rustfs:9000
RUSTFS_PUBLIC_URL=http://localhost:9000 # внешний адрес для presigned-ссылок (должен открываться браузером)
RUSTFS_ACCESS_KEY=<логин RustFS — S3 и веб-консоль>
RUSTFS_SECRET_KEY=<пароль RustFS>

MAIL_YANDEX_USERNAME=<почта Яндекс>
MAIL_YANDEX_PASSWORD=<пароль приложения>

KAFKA_BOOTSTRAP_SERVERS=kafka:29092
PGADMIN_DEFAULT_EMAIL=<email>
PGADMIN_DEFAULT_PASSWORD=<пароль>
PGADMIN_LISTEN_PORT=5050
```

**Зачем у RustFS два адреса, если значения одинаковые?** Роли у них разные — в dev они просто совпадают:

- `RUSTFS_URL` — **внутренний** endpoint, по которому backend ходит в хранилище (upload/delete картинок). В docker-compose он подменяется на `http://rustfs:9000` — имя сервиса внутри docker-сети, недоступное снаружи;
- `RUSTFS_PUBLIC_URL` — **внешний** адрес, который попадает в подпись presigned-ссылок и должен открываться браузером пользователя (поэтому в dev — `http://localhost:9000`).

Одна переменная на обе роли не подошла бы: ссылка оказалась бы недоступной пользователю (имя `rustfs` вне docker-сети не резолвится) либо backend не смог бы достучаться до хранилища. В продакшене внешний адрес — обычно домен с HTTPS, например `https://files.example.com`.

Без валидных кредов Яндекс-почты consumer продолжит работать: события Kafka не теряются, письма просто не отправятся.

### Шаг 2 — запуск

```bash
docker compose up -d
```

При первом запуске Docker соберёт образы producer/consumer (Gradle bootJar внутри multi-stage Dockerfile) — 5–15 минут; повторные запуски — 1–3 минуты. Liquibase применит схему (включая `outbox_messages`, `processed_messages`) при старте producer.

### Шаг 3 — дождаться готовности

```bash
docker compose ps        # все контейнеры healthy
curl http://localhost:8080/actuator/health
```

### Шаг 4 — убедиться, что всё работает

Логин `Sergey` / `111` (сид Liquibase; ещё есть Ilya/222, Alina/333, Tom/444 — ADMIN) → создать пост → через ~5 секунд релей доставит событие в Kafka, consumer напишет письмо подписчикам автора (у Sergey подписчик — Ilya).

### Эндпоинты Swagger

![Схема3](images/openapi_1.png)

![Схема4](images/openapi_2.png)

### Веб-интерфейсы для работы и наблюдения

| Интерфейс | Адрес | Логин / пароль | Что смотреть |
|---|---|---|---|
| **Swagger UI** (главная рабочая точка) | http://localhost:8080/swagger-ui.html | кнопка Authorize: JWT из `/api/v1/auth/login` | Все эндпоинты API |
| Стартовая страница чата (WebSocket) | http://localhost:8080/start | — | Чат двух друзей |
| Kafdrop | http://localhost:9001 | — | Топик `topic-notification-user`, DLT, группы |
| RustFS Console | http://localhost:9090/rustfs/console | из `.env` (`RUSTFS_ACCESS_KEY`/`RUSTFS_SECRET_KEY`) | Бакет `images` — картинки постов, объекты, статистика |
| pgAdmin | http://localhost:5050 | из `.env` | Таблицы, `outbox_messages` (sent_at), `processed_messages` |
| Actuator | http://localhost:8080/actuator/health | — | Health producer/consumer |

### Управление стеком

```bash
docker compose stop                        # остановить (данные в volume сохранятся)
docker compose up -d                       # запустить снова
docker compose logs -f producer_app        # логи одного сервиса
docker compose up -d --build producer_app  # пересобрать и перезапустить один сервис
docker compose down                        # убрать контейнеры (volumes сохраняются)
docker compose down -v                     # СНОС С ДАННЫМИ!
```

### Частые проблемы (troubleshooting)

| Симптом | Причина и решение |
|---|---|
| `port is already allocated` | Порт занят локальными приложениями (наружу публикуются 8080, 8081, 6379 — часто локальный Redis, 9092, 9000, 9090, 9001, 2181, 5050). PostgreSQL на хост не публикуется — конфликта с локальным 5432 нет. Освободите порт или поменяйте маппинг слева в docker-compose.yaml |
| Письма не приходят | Креды Яндекс-почты в `.env` (нужен «пароль приложения»); смотреть `docker compose logs consumer_app` |
| Картинки в постах не открываются | RustFS: проверить контейнер `rustfs` и бакет `images` в консоли `http://localhost:9090/rustfs/console`; presigned-ссылка живёт 7 дней и генерируется заново при выдаче |
| Kafka-события «не доходят» | Kafdrop (http://localhost:9001): группа `sma-consumer-group`, DLT; outbox: `select * from outbox_messages where sent_at is null` в pgAdmin |
| Контейнеры в `Restarting` | `docker compose logs <сервис>` — чаще всего не хватает переменных из `.env` |

---

## Модули проекта

- **Producer** (:8080) — REST API, WebSocket-чат, JWT-безопасность, посты с картинками, дружба/подписки, кэш Redis, Transactional Outbox;
- **Consumer** (:8081) — Kafka-консьюмер и email-рассылка с идемпотентностью;
- **Common** — общий контракт события (`PostCreatedEvent`), чтобы сериализация в Kafka не зависела от совпадения пакетов.

### Подробно о модулях

#### Producer (:8080)

Весь REST-функционал соцсети: аутентификация (JWT access 6 ч + refresh 30 дней, claim `typ` не даёт подставить refresh как access), посты (картинки — в RustFS, свежая presigned-ссылка генерируется при каждой выдаче), лента подписок с пагинацией, дружба/подписки/заявки, приватные чаты на двоих (REST + WebSocket с JWT-интерсептором). Контракт API разделён на `*Request`/`*Response`-DTO и маппится MapStruct'ом; ошибки единообразно переводятся в HTTP общим обработчиком (валидация → 400 со списком полей, чужие ресурсы → 403/404, сбои хранилища → 500 с логом). Чтение `getPost` кэшируется в Redis (`@Cacheable`, TTL 1 час), `updatePost` перезаписывает запись (`@CachePut`), `deletePost` сбрасывает (`@CacheEvict`) — запись идёт до коммита транзакции, осознанная цена описана в разделе «Надёжность». События о постах пишутся в `outbox_messages` **в транзакции поста** (см. «Надёжность»).

#### Consumer (:8081)

Консьюмер `topic-notification-user`: по событию о посте рассылает письма подписчикам автора через SMTP Яндекса. Каждый адресат изолирован (сбой одного email логируется и не мешает остальным). Идемпотентность: перед отправкой маркер `eventId` вставляется в `processed_messages` — повторная доставка (ребаланс группы, ретрай) писем не дублирует. События без `eventId` (старый формат до outbox) не поддерживаются — отклоняются с предупреждением в логе. «Ядовитые» записи (ошибка десериализации) уходят в DLT сразу — повторный разбор бессмыслен; ошибки обработки ретраятся 4 попытки (паузы 1с → 2с → 4с) и только потом попадают в DLT.

#### Common

Один класс `PostCreatedEvent` (включая `eventId`) — общий контракт Kafka для producer и consumer. REST-ответы producer'а намеренно используют собственные `*Response`-DTO: API не привязан к формату Kafka-события, а внутренние поля (имя объекта картинки в хранилище, `eventId`) наружу не вытекают.

## Основные технологии:

**Ядро:**
- Java 17, Spring Boot 3, Gradle;
- Spring Web (REST), Spring WebSocket (чат), Spring Security, валидация (Jakarta Validation), MapStruct, Lombok.

**Данные и интеграция:**
- PostgreSQL + Liquibase;
- Redis — кэш постов (TTL 1 час);
- Apache Kafka — Transactional Outbox (релей `FOR UPDATE SKIP LOCKED`), ErrorHandlingDeserializer, DLT;
- RustFS (S3) — картинки постов, presigned-URL;
- JavaMailSender (SMTP Яндекс) — письма о новых постах.

**Наблюдаемость и эксплуатация:**
- Springdoc OpenAPI (Swagger UI; контракт генерируется из аннотаций в рантайме — `/v3/api-docs`);
- Actuator health + HEALTHCHECK в Docker;
- Docker Compose; Jenkins.

**Тестирование:**
- 245+ тестов: unit (JUnit 5, Mockito), WebMvcTest (контроллеры и обработчик ошибок), DataJpaTest + Testcontainers;
- Тестовый контейнерный стенд: жизненным циклом Kafka/Redis управляет расширение Testcontainers (`@Container`), а не тестовый код — контейнер поднимается до тестов класса и останавливается после него; контекст Spring помечен `@DirtiesContext(AFTER_CLASS)`, потому что после перезапуска контейнер получает новый порт. Каждый класс получает чистый брокер и чистую БД, а имя consumer-группы теста генерируется заново (UUID) — offset'ы прошлого прогона не влияют на результат;
- Интеграционные на реальных PostgreSQL/Kafka/Redis: полный outbox-цикл (пост → outbox → релей → брокер), развязка цикла User↔Chat событием, кэш Redis (наполнение → перезапись → сброс), компенсация картинок в хранилище при откате транзакции; в consumer — дедуп повторной доставки и оба пути в DLT («ядовитое» сообщение, ретраи ошибки обработки с подсчётом попыток).

**Разработка:**
- Opencode (AI-ассистент в терминале) — парная разработка: анализ репозитория, планирование изменений с визуальным ревью (Plannotator); крупные изменения проходили цикл «план → ревью → реализация → тесты → живой smoke в docker-стеке».

## Надёжность

### Transactional Outbox (producer)

Прямая запись в Kafka из бизнес-транзакции ненадёжна (проблема двойной записи: БД и брокер не транзакционны вместе). Решение:

1. В транзакции поста атомарно пишутся и `posts`, и `outbox_messages` (один COMMIT — событие не потеряется и не уедет раньше коммита);
2. `KafkaOutboxRelay` (`@Scheduled`, 5 с) выбирает пачку до 100 записей `SELECT ... FOR UPDATE SKIP LOCKED` — параллельные инстансы не конфликтуют;
3. Отправка ждёт подтверждения брокера (`.get(10 c)`), только после успеха запись помечается `sent_at`; при сбое — повтор на следующем тике;
4. Отправленные записи старше недели удаляются (housekeeping);
5. Запись с нечитаемым payload помечается отправленной и **не публикуется** в Kafka — пустое событие без `eventId` в топик не уходит, а «вечный ретрай» не блокирует очередь.

Семантика at-least-once: падение после `send`, но до пометки даст дубль — его отсекает consumer.

### Идемпотентность consumer

Kafka гарантирует at-least-once. Повторная доставка распознаётся по `eventId` (UUID из outbox): перед рассылкой маркер вставляется атомарным `INSERT ... ON CONFLICT DO NOTHING` — и последовательный дубль (ребаланс, ретрай), и конкурентный получают 0 и тихо пропускаются. Транзакция закрывает только маркер и выборку адресатов (миллисекунды): SMTP-отправка идёт после коммита и не держит соединение БД на время рассылки; сбой выборки откатывает маркер, и Kafka-ретрай повторит событие с нуля.

Идемпотентность продюсера (`acks=all` + `enable.idempotence`) — это защита от дублей **внутри одной сессии**: брокер отбрасывает повтор, отправленный ретраем. Это **не** идемпотентность приложения — релей outbox работает в режиме at-least-once (падение между `send` и пометкой `sent_at` даёт повтор уже в новой сессии), а ребаланс группы может отдать запись другому потребителю. Поэтому прикладная защита (дедуп по `eventId` в `processed_messages`) обязательна и проверяется интеграционным тестом `duplicateDeliveryIsSkippedQuietly`.

### Consumer отправляет письмо рассылкой для подписчиков

![Схема5](images/email.png)

### JWT-безопасность

Access (6 ч) и refresh (30 дней) разделены claim'ом `typ`: refresh нельзя подставить в `Authorization`, access нельзя обменять в `/refresh`. Ошибки JWT не роняют запрос — он остаётся анонимным (401 для защищённых эндпоинтов). ADMIN-эндпоинты закрыты тремя независимыми слоями: URL-правилами цепочки фильтров, `@PreAuthorize` (включён `@EnableMethodSecurity` — без него Spring Security 6 метод-аннотации молча игнорирует) и проверками роли в самих сервисах; правила покрыты интеграционной матрицей 401/403.

### Развязка цикла UserService ↔ ChatService событием

Удаление друга публикует `FriendDeletedEvent`; чат расчищается слушателем **после коммита** в `REQUIRES_NEW`-транзакции (голый AFTER_COMMIT присоединился бы к уже закоммиченной транзакции и молча потерял DELETE — баг пойман живым smoke-тестом и закреплён интеграционным тестом).

### Анти-N+1 и свежие presigned-ссылки

- `hibernate.default_batch_fetch_size = 32` — ленивые ассоциации (author, sender, users) грузятся одним `IN (...)` на страницу; `ChatRepository.findAll` — JOIN FETCH через `@EntityGraph`;
- Presigned-ссылки RustFS живут 7 дней и **не хранятся в БД** (колонка `image_link` удалена): единственный источник правды — `image_name`, свежая ссылка генерируется при выдаче. Клиенты S3 у producer'а два: основной (endpoint `rustfs.url` — внутренний docker-адрес, upload/delete) и presign (endpoint `rustfs.public-url` — внешний адрес, попадает в подпись ссылки); region фиксирован (`us-east-1`), иначе S3-клиент перед подписью ходит за `GetBucketLocation` на endpoint своего клиента — для внешнего адреса это сетевой вызов внутрь контейнера;
- Апдейт поста без нового файла сохраняет прежнюю картинку: `image_name` меняется только при загрузке новой, а старый объект удаляется из RustFS лишь при замене — и только **после коммита** (`afterCompletion`): откат не оставит пост со ссылкой на уже стёртый файл;
- Сироты картинок чистятся откатом: если транзакция поста упала после загрузки — `afterCompletion` удаляет файл из RustFS; сбой компенсации не роняет синхронизацию (Spring исключения из `afterCompletion` глотает), а собственный try/catch логирует «сироту» с именем файла.

### Кэш постов: обновление до коммита (осознанный компромисс)

`@Cacheable` на `getPost` наполняет кэш (TTL 1 час), `@CachePut` на `updatePost` перезаписывает запись, `@CacheEvict` на `deletePost` сбрасывает. Кэш-перехватчик Spring срабатывает при **возврате из метода** — раньше коммита транзакции: порядок всегда «сначала Redis, потом COMMIT». Если коммит упадёт уже после успешного метода (ошибка флаша, обрыв соединения с БД), PostgreSQL откатится к старому значению, а Redis будет хранить новое — такой «фантом» живёт до конца TTL. Компромисс принят осознанно:

- окно опасности узкое: бизнес-ошибки (валидация, 403/404, сбой загрузки картинки) вылетают **из метода**, и `@CachePut` при этом Redis не трогает — рассинхрон возможен только при сбое **самого коммита**;
- фантом самолечится: следующий `updatePost`/`deletePost` того же поста перезапишет или сбросит ключ, а TTL 1 час ограничивает срок жизни сверху;
- обратное направление безвредно: откат после `@CacheEvict` в `deletePost` оставит ключ выметенным — следующий читатель промахнётся и перечитает **корректные** данные из БД (цена — один лишний SELECT, не ложные данные);
- альтернативы — `TransactionAwareCacheDecorator` (откладывает put/evict до afterCommit) или ручные afterCommit-синхронизации, как у картинок, — усложнили бы декларативный кэш ради мизерной вероятности.

Цена задокументирована в javadoc `PostServiceImpl`, поведение кэша закреплено интеграционным `PostServiceCachingTest` на реальном Redis.

## Известные особенности

- **RustFS**: S3-совместимое объектное хранилище на Rust (Apache 2.0, активно развивается): S3-API на :9000, веб-консоль на `http://localhost:9090/rustfs/console` (логин/пароль — `RUSTFS_ACCESS_KEY`/`RUSTFS_SECRET_KEY` из `.env`). Бакет `images` создаётся автоматически при первой загрузке картинки;
- **Ссылка на картинку в письме и посте** подписывается внешним адресом хранилища (`RUSTFS_PUBLIC_URL`, по умолчанию `http://localhost:9000`) и **открывается с машины, где запущен стек** — проверено живым smoke-тестом. Из интернета ссылка не работает (нужен публичный домен и HTTPS) — осознанное упрощение учебного проекта;
- **Общая БД у producer и consumer**: паттерн «database per service» сознательно не соблюдён — оба сервиса работают с одним PostgreSQL (consumer читает `users`/`followers` для адресатов рассылки, а таблицу `processed_messages` создаёт Liquibase producer'а). Упрощение принято ради учебного стека: разделение потребует вынести адресатов в событие (снапшот email'ов при создании поста) или проекцию у consumer'а.
