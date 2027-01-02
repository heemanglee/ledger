# ledger

Kotlin + Spring Boot로 만드는 작은 가계부 API입니다.

## 버전

| 항목 | 버전 |
| --- | --- |
| Spring Boot | 3.5.8 |
| Kotlin | 2.2.21 |
| Java (toolchain) | 21 |
| Gradle (Wrapper) | 9.9.4 |
| MySQL | 8.4.13 |
| 빌드 스크립트 | Gradle Kotlin DSL (`build.gradle.kts`) |

## 실행

Docker Compose로 앱과 MySQL을 함께 실행합니다.

```bash
docker compose up --build
```

서버는 `http://localhost:8080`에서 뜹니다. MySQL이 healthy 상태가 된 뒤 앱이 시작되고, 스키마는 Flyway 마이그레이션(`src/main/resources/db/migration`)으로 만듭니다.

앱만 로컬에서 실행하려면 MySQL만 먼저 띄웁니다.

```bash
docker compose up mysql
./gradlew bootRun
```

## API 문서

앱을 실행한 뒤 `http://localhost:8080/swagger-ui.html`에서 API를 확인하고 호출할 수 있습니다.

- [OpenAPI 스펙](docs/api/openapi.yaml): 경로, 요청과 응답 필드, 상태 코드, 예시
- [API 가이드](docs/api/guide.md): 멱등성, 오류별 재시도 기준, 계좌 유형

API를 변경한 뒤에는 MySQL을 실행한 상태에서 스펙을 다시 생성합니다.

```bash
./gradlew generateOpenApiDocs
```

## 설계 결정

설계 결정과 그 이유는 [ADR 문서](docs/decisions)에 결정마다 파일 하나로 기록합니다. 상태가 `제안`인 결정은 아직 코드에 반영되지 않은 내용입니다.

## 코드 포맷

ktlint 규칙(`.editorconfig`)을 Spotless로 검사한다. `./gradlew build`는 포맷 위반이 있으면 실패한다.

```bash
./gradlew spotlessApply   # 자동 수정
./gradlew spotlessCheck   # 검사만
```

커밋할 때 자동으로 포맷하려면 클론 후 한 번 훅 경로를 등록한다.

```bash
git config core.hooksPath .githooks
```

등록하면 `.githooks/pre-commit`이 스테이징된 `.kt`, `.kts` 파일을 `spotlessApply`로 포맷한 뒤 다시 스테이징한다.

## 테스트

테스트 기본값은 운영과 같은 MySQL 8.4.13입니다. Docker를 실행한 상태에서 테스트하면 Testcontainers가 `mysql:8.4.13` 컨테이너를 띄우고, 메인 Flyway 마이그레이션을 그대로 적용합니다.

```bash
./gradlew test
```

## MySQL 접속

| 항목 | 값 |
| --- | --- |
| Host | `localhost` (compose 안에서는 `mysql`) |
| Port | `3306` |
| Database | `ledger` |
| Username | `ledger` |
| Password | `ledger` |
| 기본 charset / collation | `utf8mb4` / `utf8mb4_0900_ai_ci` |

`transactions.idempotency_key` 컬럼만 대소문자와 악센트를 구분하는 `utf8mb4_0900_as_cs` collation을 사용합니다. 데이터는 Docker 볼륨 `ledger-mysql-data`에 저장되어 컨테이너를 다시 만들어도 유지됩니다.

`transactions`의 기록은 수정하거나 삭제할 수 없습니다. `UPDATE`와 `DELETE`를 실행하면 트리거가 오류 1644로 거절합니다.
