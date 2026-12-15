# 폐쇄망(망분리) 반입 가이드

금융·공공 고객사는 인터넷이 차단된 개발망인 경우가 많다. **반입 전에 인터넷 환경에서 미리 준비**한다.

## 1. 반입 전 준비 (인터넷 환경)

### Backend 의존성
```bash
cd backend
# 의존성 + 플러그인을 로컬 캐시에 모두 받기
./gradlew build -PexcludeIntegration --refresh-dependencies
# Gradle 배포판 + 캐시 묶기
tar czf gradle-cache.tgz -C ~/.gradle caches wrapper
```
- 고객사에 Nexus/Artifactory 가 있으면: 사내 저장소에 업로드하고 `repositories { maven { url = uri("https://nexus.고객사/repository/maven-public/") } }` 로 교체
- 없으면: `gradle-cache.tgz` 를 반입해 `~/.gradle` 에 풀고 `./gradlew build --offline -PexcludeIntegration`
- `settings.gradle.kts` 의 foojay toolchain 플러그인은 JDK 자동 다운로드용 → 폐쇄망에서는 **삭제**하고 JDK 25 를 직접 설치

### JDK
- Eclipse Temurin 25 (LTS) 설치 파일 (Windows msi / Linux tar.gz) 반입
- 고객사가 특정 JDK(Oracle, Zulu, 국산 WAS 번들) 를 요구하면 버전만 25 이상 확인

### Frontend 의존성
```bash
cd frontend
npm ci
# 방법 A) node_modules 통째로 반입 (OS/CPU 아키텍처 동일해야 함 - rolldown/esbuild native binary)
tar czf node_modules.tgz node_modules
# 방법 B) npm cache 반입 후 오프라인 설치
npm cache verify && tar czf npm-cache.tgz -C ~/.npm _cacache
#   반입 후: npm ci --offline --cache <풀어놓은 경로>
```
- 호스트에서 설치할 때 사내 npm 프록시 주소는 사용자 `.npmrc`에 지정한다.
- ⚠ 개발 PC(Windows)와 빌드 서버(Linux) 아키텍처가 다르면 native binary 패키지가 달라 방법 A 불가 → 빌드 서버 기준으로 준비

### Docker 빌드에서 사내 npm 레지스트리 사용

빌드 환경에서 접근 가능한 사내 npm 프록시 주소를 저장소 밖의 `.npmrc`에 지정한다. 인증이 필요하면 레지스트리의 호스트와 경로에 한정해 토큰을 같은 파일에 설정한다. 빌드 시크릿은 `npm ci` 단계에만 마운트된다. [Docker 빌드 시크릿](https://docs.docker.com/build/building/secrets/)

```ini
registry=https://nexus.example.com/repository/npm-group/
# 인증을 사용하는 경우 아래 줄을 추가하고 토큰 값을 채운다.
# //nexus.example.com/repository/npm-group/:_authToken=
```

개발용 Compose는 `.env`의 `COMPOSE_FILE` 목록 끝에 `docker-compose.npm-registry.yml`을 추가한다. PostgreSQL 기본 구성의 예시는 아래와 같다. MySQL·Oracle을 쓰면 이미 선택한 DB용 파일도 목록에 유지한다.

```dotenv
COMPOSE_FILE=docker-compose.yml:docker-compose.npm-registry.yml
NPMRC_FILE=/절대/경로/npmrc
```

```bash
docker compose --profile app build --no-cache frontend
make up
```

운영 Compose는 `.env.prod`에 `NPMRC_FILE`을 지정하고 사내 레지스트리 설정을 적용해 이미지를 빌드한 뒤 배포한다.

```bash
docker compose -f docker-compose.prod.yml -f docker-compose.npm-registry.yml --env-file .env.prod build --no-cache frontend
docker compose -f docker-compose.prod.yml --env-file .env.prod build backend
make prod-up PROD_BUILD=
```

Compose 없이 빌드할 때는 `docker build --secret id=npmrc,src=/절대/경로/npmrc ./frontend`를 사용한다. 레지스트리를 처음 적용하거나 설정을 바꾼 뒤에는 `--no-cache`로 프런트엔드를 빌드해 기존 설치 레이어를 재사용하지 않게 한다. [Docker 빌드 캐시](https://docs.docker.com/build/cache/invalidation/#build-secrets)

### Docker 이미지
```bash
DB_IMAGE=postgres:17-alpine
# MySQL 개발 환경: DB_IMAGE=mysql:8.4
# Oracle 개발 환경: DB_IMAGE=gvenzl/oracle-free:23-slim-faststart
IMAGES="eclipse-temurin:25-jdk eclipse-temurin:25-jre node:22-alpine nginxinc/nginx-unprivileged:1.29-alpine $DB_IMAGE"
for image in $IMAGES; do docker pull "$image"; done   # docker pull 은 이미지를 하나씩만 받는다
docker save -o images.tar $IMAGES
# 반입 후: docker load -i images.tar → 사내 registry 로 tag/push
```
Dockerfile 의 `ARG JDK_IMAGE / JRE_IMAGE / NODE_IMAGE / NGINX_IMAGE` 를 사내 registry 경로로 지정:
```bash
docker build --build-arg JRE_IMAGE=registry.고객사/base/temurin:25-jre ...
```

Oracle 개발용 Compose에는 위 Oracle Free 이미지를 반입한다. 대상 Docker 호스트와 같은 아키텍처에서 이미지를 준비하고, 사내 레지스트리 이름으로 반입하면 `docker-compose.oracle.yml`의 `image`를 그 이름에 맞춘다. 반입 후 `.env`에서 Oracle Compose 파일과 포트를 선택하고 `make up`, `make smoke`로 확인한다. `make up`은 앱 이미지도 빌드하므로 폐쇄망에서 빌드할 경우 Gradle·npm 의존성을 Docker 빌드 환경에 준비한다. 사내 저장소를 사용할 때는 빌드 컨테이너에서도 접근할 수 있게 설정한다. [Oracle Compose 설정](../README.md#1-a-전체-스택-한-번에-실행-docker-compose)

외부 Oracle을 사용하는 운영 배포에는 Oracle Free 컨테이너 이미지 대신 운영 Oracle 연결 정보를 준비한다. Gradle 캐시 또는 사내 저장소에 Oracle JDBC 드라이버와 Flyway Oracle 모듈을 포함하고, `.env.prod`에 `DB_VENDOR=oracle`과 운영 JDBC URL을 지정한다. [Oracle 운영 설정](DATABASES.md#oracle-프로젝트)

## 2. 폐쇄망에서 달라지는 것

| 항목 | 조치 |
|---|---|
| 폰트 | 시스템 폰트 사용 중 (Pretendard 미설치 시 맑은 고딕) — 웹폰트 CDN 사용 금지, 필요 시 `public/fonts` 에 포함 |
| 외부 CDN | 사용하지 않음 (모든 자원 번들링) |
| Testcontainers | Docker Hub 접근 불가 → `-PexcludeIntegration` 또는 사내 registry 이미지로 `PostgreSQLContainer("registry.../postgres:17")` |
| 시간 동기화 | ShedLock 은 DB 시간 기준(`usingDbTime`)이라 서버 시계 차이 무관 |
| 암호모듈 | 국정원 검증필 암호모듈(ARIA/SEED) 요구 시 `AesGcmCipher` 를 고객사 모듈 래퍼로 교체 |
| DB | 개발 환경에서 선택한 PostgreSQL 17·MySQL 8.4·Oracle Free 23 이미지와 해당 JDBC 드라이버·Flyway 모듈을 준비한다. [DB별 설정](DATABASES.md) |
