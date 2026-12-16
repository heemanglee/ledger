# ledger

Kotlin + Spring Boot로 만드는 작은 가계부 API입니다.

## 버전

| 항목 | 버전 |
| --- | --- |
| Spring Boot | 3.5.8 |
| Kotlin | 2.2.21 |
| Java (toolchain) | 21 |
| Gradle (Wrapper) | 9.9.4 |
| 빌드 스크립트 | Gradle Kotlin DSL (`build.gradle.kts`) |

## 실행

```bash
./gradlew bootRun
```

서버는 `http://localhost:8080`에서 뜹니다.

## 테스트

```bash
./gradlew test
```

## H2 DB 접속

H2 파일 DB(`./data/ledger`)를 사용합니다. 데이터는 프로젝트 루트의 `data/` 디렉터리에 저장되어 서버를 재시작해도 유지됩니다. 서버가 실행 중일 때 H2 콘솔로 접속할 수 있습니다.

1. 서버를 실행한 뒤 브라우저에서 `http://localhost:8080/h2-console` 엽니다.
2. 로그인 화면에 다음 값을 입력하고 **Connect**를 누릅니다.

| 항목 | 값 |
| --- | --- |
| Driver Class | `org.h2.Driver` |
| JDBC URL | `jdbc:h2:file:./data/ledger` |
| User Name | `sa` |
| Password | (비워 둠) |
