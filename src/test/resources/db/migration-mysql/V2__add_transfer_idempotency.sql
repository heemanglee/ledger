-- src/main/resources/db/migration/V2__add_transfer_idempotency.sql을 MySQL 문법으로 옮긴 테스트 전용 스크립트다.
-- 메인 스크립트를 바꾸면 이 파일도 같이 바꾼다.

alter table transactions add column idempotency_key varchar(255);

alter table transactions add column transfer_out_id bigint;

alter table transactions add constraint uk_transactions_account_idempotency_key unique (account_id, idempotency_key);

create index idx_transactions_transfer_out_id on transactions (transfer_out_id);
