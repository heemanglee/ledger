-- 이체 멱등성: 같은 Idempotency-Key로 다시 들어온 이체 요청을 처음 결과로 응답하기 위한 컬럼이다.
-- 키는 TRANSFER_OUT 레코드에만 저장하고, 나머지 거래 유형은 null로 둔다.
-- 키는 불투명한 식별자라 대소문자와 악센트가 다르면 다른 키로 판단해야 하므로,
-- 테이블 기본 collation과 달리 이 컬럼만 utf8mb4_0900_as_cs를 쓴다.
alter table transactions
    add column idempotency_key varchar(255)
        character set utf8mb4
        collate utf8mb4_0900_as_cs;

-- 이 값으로 한 이체의 출금 계좌(OUT.account_id)와 입금 계좌(IN.account_id)를 함께 찾을 수 있다.
alter table transactions add column transfer_out_id bigint;

-- 여기서 account_id는 출금 계좌다.
alter table transactions add constraint uk_transactions_account_idempotency_key unique (account_id, idempotency_key);

create index idx_transactions_transfer_out_id on transactions (transfer_out_id);
