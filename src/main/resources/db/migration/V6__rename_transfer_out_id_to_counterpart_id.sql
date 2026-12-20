-- 쌍 기록 연결 컬럼을 이체 전용 이름에서 일반 이름으로 바꾼다.
-- counterpart_id는 쌍 기록의 두 번째 레코드에만 저장하고, 값은 짝인 첫 번째 레코드의 id다.
-- 현재는 TRANSFER_IN에만 TRANSFER_OUT의 id가 들어간다.
-- drop 후 add가 아니라 rename이므로 기존 값과 인덱스 정의가 그대로 보존된다.
alter table transactions rename column transfer_out_id to counterpart_id;

alter table transactions
    rename index idx_transactions_transfer_out_id to idx_transactions_counterpart_id;
