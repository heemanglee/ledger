# syntax=docker/dockerfile:1

# 빌드 단계: Gradle Wrapper로 실행 가능한 jar를 만든다. 테스트는 MySQL 컨테이너가 필요하므로 이미지 빌드에서는 건너뛴다.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

COPY gradle gradle
COPY gradlew build.gradle.kts settings.gradle.kts ./
RUN ./gradlew --no-daemon dependencies

COPY src src
RUN ./gradlew --no-daemon bootJar -x test

# 실행 단계: JRE만 두고 비루트 사용자로 실행한다.
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --create-home app
COPY --from=build /workspace/build/libs/ledger-0.0.1-SNAPSHOT.jar /app/app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
