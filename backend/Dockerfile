# 운영 이미지 (deploy/deploy.sh가 linux/arm64로 빌드). 맥 · EC2 Graviton 모두 arm64
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# 의존성만 먼저 받아 두면 코드만 바뀐 빌드는 이 층을 다시 쓴다
RUN --mount=type=cache,target=/root/.gradle ./gradlew dependencies --no-daemon -q > /dev/null
COPY src src
# 테스트는 CI에서 돈다
RUN --mount=type=cache,target=/root/.gradle ./gradlew bootJar --no-daemon -q -x test \
    && cp build/libs/*-SNAPSHOT.jar /app.jar
# RDS 인증서 묶음 (DB 접속 sslmode=verify-full)
ADD https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /rds-ca.pem

FROM eclipse-temurin:25-jre
RUN useradd --system --no-create-home --shell /usr/sbin/nologin scene
COPY --from=build /app.jar /app/app.jar
COPY --from=build --chmod=444 /rds-ca.pem /app/rds-ca.pem
USER scene
EXPOSE 8080
# 메모리 · 시간대 옵션은 deploy/compose.yaml의 JAVA_TOOL_OPTIONS
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
