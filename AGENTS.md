# ledger

Kotlin과 Spring Boot로 만든 가계부 API다. 실행 방법과 버전은 `README.md`를 본다.

## API 문서

- `docs/api/openapi.yaml`: 경로, 요청과 응답 필드, 상태 코드, 예시. API를 호출하거나 변경하기 전에 해당 경로를 찾아 읽는다.
- `docs/api/guide.md`: 멱등성, 409 재시도 기준, SYSTEM 계좌 제한. 입금, 출금, 이체, 오류 처리를 다룰 때 읽는다.

문서에 없는 필드나 상태 코드를 추측하지 않는다. 문서와 코드가 다르면 코드를 기준으로 판단하고, 차이를 사용자에게 알린다.

## 설계 결정

`docs/decisions/`의 ADR 문서에 설계 결정과 그 이유를 결정마다 파일 하나로 기록한다. 코드의 동작이나 구조, DB 스키마를 변경하기 전에 파일 목록을 확인하고 관련 ADR 문서를 읽는다.

- 상태가 `확정`인 결정과 다르게 구현해야 한다면 먼저 사용자에게 알리고 확인받는다.
- 상태가 `제안`인 결정은 아직 코드에 반영되지 않았다. 현재 동작으로 설명하지 않는다.
- 결정을 바꿀 때는 기존 파일의 상태를 `대체됨(000N)`으로 바꾸고, 다음 번호로 새 파일을 추가한다. 형식은 기존 파일을 따른다.
- 새 결정은 사용자가 정한 내용만 기록한다. 이유를 추측해서 적지 않는다.

## API를 변경할 때

1. 발생하는 404와 409를 컨트롤러 메서드의 `@ApiResponse`에 반영한다. 공통 400은 `GlobalExceptionHandler`가 스펙에 추가한다.
2. 응답 필드나 오류 메시지를 바꿨다면 `common/SuccessExamples.kt`와 `common/ErrorExamples.kt`의 예시도 수정한다.
3. MySQL을 실행한 상태에서 `./gradlew generateOpenApiDocs`로 `docs/api/openapi.yaml`을 다시 생성한다. 이 파일은 직접 수정하지 않는다.
4. 동작 규칙이 바뀌었다면 `docs/api/guide.md`를 수정한다.

## 검증

- `./gradlew build`: 테스트와 포맷 검사. Docker가 실행 중이어야 한다.
- `./gradlew spotlessApply`: 포맷 자동 수정.
