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

## H2 DB 접속

H2 메모리 DB를 사용합니다. 서버가 실행 중일 때만 접속할 수 있고, 서버를 끄면 데이터가 사라집니다.

1. 서버를 실행한 뒤 브라우저에서 `http://localhost:8080/h2-console`을 엽니다.
2. 로그인 화면에 다음 값을 입력하고 **Connect**를 누릅니다.

| 항목 | 값 |
| --- | --- |
| Driver Class | `org.h2.Driver` |
| JDBC URL | `jdbc:h2:mem:ledger` |
| User Name | `sa` |
| Password | (비워 둠) |

3. 거래 기록은 `transactions` 테이블에 있습니다.

```sql
SELECT * FROM transactions;
```

JDBC URL의 기본값은 `jdbc:h2:~/test`처럼 다른 값이 채워져 있을 수 있습니다. 반드시 `jdbc:h2:mem:ledger`로 바꿔야 애플리케이션과 같은 DB에 접속됩니다.
