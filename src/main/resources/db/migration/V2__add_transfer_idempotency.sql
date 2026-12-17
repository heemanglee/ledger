-- 이체 멱등성: 같은 Idempotency-Key로 다시 들어온 이체 요청을 처음 결과로 응답하기 위한 컬럼이다.
-- 키는 TRANSFER_OUT 레코드에만 저장하고, 나머지 거래 유형은 null로 둔다.
alter table transactions add column idempotency_key varchar(255);

-- TRANSFER_IN 레코드에만 짝이 되는 TRANSFER_OUT의 id를 저장한다.
-- 이 값으로 한 이체의 출금 계좌(OUT.account_id)와 입금 계좌(IN.account_id)를 함께 찾을 수 있다.
alter table transactions add column transfer_out_id bigint;

-- account_id는 출금 계좌다. null은 서로 같다고 보지 않으므로 키가 없는 거래 기록은 제약을 받지 않는다.
alter table transactions add constraint uk_transactions_account_idempotency_key unique (account_id, idempotency_key);

create index idx_transactions_transfer_out_id on transactions (transfer_out_id);
