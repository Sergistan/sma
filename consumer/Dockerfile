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
EXPOSE 8081
COPY --from=build /src/consumer/build/libs/KafkaConsumer-for-SMA-0.0.1-SNAPSHOT.jar app.jar
CMD ["java", "-jar", "app.jar"]
