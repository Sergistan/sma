# syntax=docker/dockerfile:1
FROM gradle:8.5-jdk17 AS build
WORKDIR /src

# Один COPY: лишние файлы отсекает .dockerignore (.git, build, .env, .idea).
# Кэш Gradle живёт в cache-mount: он не попадает в слои образа и переживает
# пересборки (зависимости не скачиваются заново).
COPY . .
RUN --mount=type=cache,target=/home/gradle/.gradle gradle --no-daemon :consumer:bootJar

FROM eclipse-temurin:17-jre
# Приложение работает от непривилегированного пользователя.
RUN groupadd -r appuser && useradd -r -g appuser appuser
USER appuser
EXPOSE 8081
# app.jar — стабильное имя bootJar из build.gradle: смена version проекта не ломает COPY.
# --chown: файл принадлежит appuser, а не root (COPY выполняется билдером, не контейнером).
COPY --from=build --chown=appuser:appuser /src/consumer/build/libs/app.jar app.jar
# bash с /dev/tcp есть в Ubuntu-варианте eclipse-temurin:17-jre (в *-alpine его нет —
# при смене тега на alpine healthcheck надо переписать). /actuator/health открыт:
# в consumer Spring Security отсутствует, exposure.include=health в application.yaml.
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=5 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8081 && printf "GET /actuator/health HTTP/1.0\r\n\r\n" >&3 && grep -q 200 <&3' || exit 1
CMD ["java", "-jar", "app.jar"]
