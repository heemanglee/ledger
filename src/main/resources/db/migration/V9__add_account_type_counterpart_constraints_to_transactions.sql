-- 거래 기록의 계좌, 거래 유형, 쌍 기록의 1:1 연결을 DB가 강제하게 한다.
-- MySQL은 DDL을 롤백할 수 없으므로, 일부 제약만 적용된 채 실패하지 않도록 alter table 하나로 묶는다.
--
-- fk_transactions_account: account_id로 시작하는 uk_transactions_account_idempotency_key를 인덱스로 사용하므로 새로 만들지 않는다.
-- ck_transactions_type: 테이블 기본 collation(ai_ci)은 대소문자를 구분하지 않아 'deposit'도 통과한다.
--   TransactionType 상수 이름과 정확히 같은 값만 허용하도록 as_cs로 비교한다.
-- uk_transactions_counterpart_id: 한 기록을 짝으로 가리키는 기록은 최대 1건이다. null은 여러 건 저장할 수 있다.
--   이 유니크 인덱스가 조회와 fk_transactions_counterpart에 쓰이므로 기존 일반 인덱스는 지운다.
alter table transactions
    add constraint fk_transactions_account foreign key (account_id) references accounts (id)
        on delete restrict,
    add constraint ck_transactions_type check (
        type collate utf8mb4_0900_as_cs in ('DEPOSIT', 'WITHDRAW', 'TRANSFER_IN', 'TRANSFER_OUT')
        ),
    add constraint uk_transactions_counterpart_id unique (counterpart_id),
    drop index idx_transactions_counterpart_id;
