# syntax=docker/dockerfile:1
# =========================================================
# Backend image (multi-stage)
#  1) build   : Gradle 로 bootJar 생성 (Gradle 캐시 mount 로 재빌드 가속)
#  2) extract : Spring Boot layered jar 분리 → 의존성 레이어 캐시 재사용
#  3) runtime : JRE only, non-root
# 폐쇄망: base image 를 사내 registry 로 바꾸고, gradle 은 사내 Nexus 를 보도록 init script 사용 (docs/AIRGAP.md)
# =========================================================
ARG JDK_IMAGE=eclipse-temurin:25-jdk
ARG JRE_IMAGE=eclipse-temurin:25-jre

FROM ${JDK_IMAGE} AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon dependencies > /dev/null 2>&1 || true
COPY src ./src
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon bootJar -x test

FROM ${JDK_IMAGE} AS extract
WORKDIR /extract
COPY --from=build /workspace/build/libs/app.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

FROM ${JRE_IMAGE} AS runtime
WORKDIR /app
RUN groupadd --system app && useradd --system --gid app --home /app app \
    && mkdir -p /app/logs /app/data /app/audit-archive && chown -R app:app /app
COPY --from=extract /extract/extracted/dependencies/ ./
COPY --from=extract /extract/extracted/spring-boot-loader/ ./
COPY --from=extract /extract/extracted/snapshot-dependencies/ ./
COPY --from=extract /extract/extracted/application/ ./
COPY --chmod=755 docker-entrypoint.sh /usr/local/bin/docker-entrypoint.sh
COPY --chmod=755 healthcheck.sh /usr/local/bin/healthcheck.sh
USER app

ENV TZ=Asia/Seoul \
    SPRING_PROFILES_ACTIVE=prod \
    LOG_PATH=/app/logs \
    FILE_BASE_PATH=/app/data/files \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8"

EXPOSE 8080
# 준비 상태(/actuator/health/readiness) 점검: docker compose · docker run 배포용. JRE 이미지에 curl/wget 이 없어 bash 스크립트 사용
# K8s 는 이 HEALTHCHECK 를 무시하고 liveness/readiness probe 를 쓴다
# start-period 240s: 느린 VM·첫 Flyway 실행에서도 기동 중에 unhealthy 로 판정하지 않도록 (make up 대기 300s 보다 짧게).
#   빠른 호스트에서는 첫 성공 즉시 healthy 가 되고, 기동 실패는 컨테이너 종료로 바로 드러나므로 대기가 늘지 않는다
HEALTHCHECK --interval=5s --timeout=3s --start-period=240s --retries=3 CMD ["healthcheck.sh"]
# 빈 값 환경변수를 미설정으로 정리한 뒤 java 실행 (docker-entrypoint.sh 참고)
ENTRYPOINT ["docker-entrypoint.sh"]
