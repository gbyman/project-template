# 프로젝트별 데이터베이스 선택

| 실행 방식 | PostgreSQL 17 (기본) | MySQL 8.4 | Oracle Database Free 23 |
|---|---|---|---|
| 개발용 Compose | `.env.example`을 `.env`로 복사하고 `make up` | 같은 파일에서 `COMPOSE_FILE=docker-compose.yml:docker-compose.mysql.yml`, `DB_PORT=3306` 설정 후 `make up` | `COMPOSE_FILE=docker-compose.yml:docker-compose.oracle.yml`, `DB_PORT=1521` 설정 후 `make up` |
| IDE 또는 호스트 JVM | `make db` 후 `make be` | 위 Compose 설정으로 `make db` 후 `SPRING_PROFILES_ACTIVE=local,mysql make be` | 위 Compose 설정으로 `make db` 후 `SPRING_PROFILES_ACTIVE=local,oracle make be` |
| 운영 Compose 내장 DB | `COMPOSE_PROFILES=db`, `DB_VENDOR=postgresql`, `DB_URL=jdbc:postgresql://postgres:5432/app` | `COMPOSE_PROFILES=mysql`, `DB_VENDOR=mysql`, `DB_URL=jdbc:mysql://mysql:3306/app` | 운영은 외부 Oracle 연결 사용 |
| 외부 운영 DB | 내장 DB 프로필을 비우고 외부 JDBC URL 지정 | 내장 DB 프로필을 비우고 `DB_VENDOR=mysql` 및 외부 MySQL JDBC URL 지정 | 내장 DB 프로필을 비우고 `DB_VENDOR=oracle`, `DB_URL=jdbc:oracle:thin:@//host:1521/service` 지정 |

운영 설정은 `.env.prod`에 둔다. 호스트 JVM에는 DB 이름·포트·자격 증명을 바꾼 경우 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`도 전달한다. Windows Compose의 파일 목록 구분자는 기본적으로 세미콜론이다. DB 선택은 신규 프로젝트 설치를 기준으로 한다. 엔진을 교체하는 기존 프로젝트는 별도의 데이터 이전과 검증이 필요하다.

PostgreSQL은 기존 Flyway 이력과 체크섬을 사용한다. MySQL은 `db/mysql/migration`과 로컬용 `db/mysql/seed`를 사용한다. MySQL은 InnoDB, utf8mb4, 대소문자를 구분하는 정렬 규칙(`utf8mb4_0900_as_cs`)을 기준으로 한다. 정렬 규칙은 마이그레이션(V12)이 DB와 테이블에 직접 지정하므로 서버의 `--collation-server` 설정에 의존하지 않는다. 시각은 앱 시계(KST)로 저장하며 DB 서버 시간대와 무관하다. 스트리밍 조회용 `useCursorFetch`는 연결 속성으로 켜지므로 `DB_URL`에 따로 넣지 않아도 된다. 내장 DB의 백업·복원은 두 엔진 모두 `make prod-backup`과 `make prod-restore-check`로 실행한다. 외부 DB 백업은 해당 운영 환경의 도구를 사용한다.

MySQL 외부 DB는 트리거 생성 권한과 서버의 바이너리 로그 정책을 확인한다. 바이너리 로그가 켜진 MySQL 8(기본값)에서는 서버에 `log_bin_trust_function_creators=ON`을 설정하거나 마이그레이션 계정에 SUPER 권한이 있어야 감사 로그 트리거를 만들 수 있다. 둘 다 없으면 앱이 마이그레이션을 시작하기 전에 이 이유로 기동을 멈춘다. 운영 애플리케이션 계정에는 DROP·ALTER 권한을 제한하고 스키마 변경은 마이그레이션 계정으로 수행하는 구성이 권장된다. MySQL에서 FOREIGN_KEY_CHECKS를 비활성화할 수 있는 DDL 계정은 감사 테이블의 TRUNCATE 보호를 우회할 수 있다.

## Oracle 프로젝트

운영에서는 Oracle 23 계열의 PDB에 전용 애플리케이션 스키마를 준비한다. Flyway 실행 계정에는 대상 스키마의 테이블·시퀀스·트리거 생성 권한과 테이블스페이스 할당량이 필요하다. 운영 DB와 첨부파일은 운영 환경의 도구로 백업하고, 격리된 복원 환경에서 `verify-backup` 명령으로 DB와 파일 및 감사 로그 체인을 확인한다. [외부 DB 복원 점검](DEPLOY.md) · [Flyway Oracle 문서](https://documentation.red-gate.com/flyway/reference/database-driver-reference/oracle-database)

Oracle은 `db/oracle/migration`과 `db/oracle/seed`를 사용한다. 로컬 컨테이너의 기본 서비스 이름은 `FREEPDB1`이고, 스키마 이름은 `DB_USERNAME`으로 설정한다. Oracle용 MyBatis 페이징은 `OFFSET … FETCH`를 사용한다. 감사 로그는 잠금 행과 UPDATE·DELETE·TRUNCATE 차단 트리거로 보호한다.

새 DB를 추가할 때는 프로필, JDBC·Flyway 모듈, 마이그레이션과 시드, MyBatis 방언, 배치 등록 잠금, 감사 로그 보호를 검토한다. 각 분기는 실제 DB에서 검증한다.

백엔드 디렉터리에서 `./gradlew build mysqlTest oracleTest`로 검증한다. PostgreSQL·MySQL 내장 DB 백업은 루트의 `./scripts/test-backup-restore.sh postgresql` 또는 `./scripts/test-backup-restore.sh mysql`로 검증한다.
