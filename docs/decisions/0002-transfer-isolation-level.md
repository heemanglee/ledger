# 0002. 이체의 격리 수준을 READ_COMMITTED로 변경

- 상태: 제안
- 날짜: 2026-12-30

## 배경
이체는 MySQL의 기본 격리 수준인 REPEATABLE_READ를 쓴다. 같은 키의 이체가 동시에 들어오면, 늦은 요청은 락을 얻은 뒤 키를 다시 조회해도 먼저 커밋된 기록을 보지 못한다. 첫 조회 때 만든 read view를 계속 읽기 때문이다. 그래서 `TRANSFER_OUT`을 저장할 때 유니크 제약 위반이 나고 409로 응답한다.

입금과 출금은 READ_COMMITTED라서 같은 상황에 201과 처음 결과를 반환한다([0003](0003-deposit-withdraw-isolation-level.md)). 같은 멱등성 규칙인데 이체만 응답이 다르다.

## 결정
`TransferService.transfer`의 격리 수준을 입금, 출금과 같은 READ_COMMITTED로 바꾼다.

## 이유
- **REPEATABLE_READ를 유지하는 방법:** 유니크 제약이 있어 이체는 한 번만 실행된다. 하지만 클라이언트가 409의 원인을 구분하고 같은 키로 다시 요청해야 처음 결과를 받는다.
- **REPEATABLE_READ에서 키를 잠금 읽기로 재조회하는 방법:** 최신 커밋을 볼 수 있지만, 아직 없는 키를 조회하면 gap lock이 걸려 다른 트랜잭션과 데드락이 날 수 있다. 입금에서도 같은 이유로 선택하지 않았다.

## 결과
- 동시에 들어온 같은 이체 요청도 처음 결과를 받는다. 입금, 출금, 이체의 멱등성 동작이 같아진다.
- 한 트랜잭션에서 같은 행을 두 번 조회하면 값이 다를 수 있다. 잔액은 `FOR UPDATE`로 읽은 값으로 계산하므로 영향이 없다.
- REPEATABLE_READ의 동작을 고정한 `TransferIdempotencyConcurrencyMySqlTest`와 `docs/api/guide.md`의 409 재시도 기준을 함께 고쳐야 한다.
- 아직 코드에 반영하지 않았다. 반영하면 상태를 확정으로 바꾼다.
