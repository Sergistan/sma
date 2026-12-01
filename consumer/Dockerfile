FROM gradle:8.5-jdk17 AS build
WORKDIR /src

COPY settings.gradle build.gradle ./
COPY common/build.gradle common/build.gradle
COPY producer/build.gradle producer/build.gradle
COPY consumer/build.gradle consumer/build.gradle
RUN --mount=type=cache,target=/home/gradle/.gradle gradle --no-daemon :consumer:dependencies > /dev/null 2>&1 || true

COPY common/ common/
COPY producer/ producer/
COPY consumer/ consumer/
RUN --mount=type=cache,target=/home/gradle/.gradle gradle --no-daemon :consumer:bootJar

FROM eclipse-temurin:17-jre
RUN groupadd -r appuser && useradd -r -g appuser appuser
USER appuser
EXPOSE 8081
COPY --from=build /src/consumer/build/libs/KafkaConsumer-for-SMA-0.0.1-SNAPSHOT.jar app.jar
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=5 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8081 && printf "GET /actuator/health HTTP/1.0\r\n\r\n" >&3 && grep -q 200 <&3' || exit 1
CMD ["java", "-jar", "app.jar"]
