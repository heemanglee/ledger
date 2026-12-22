-- 거래 기록의 금액과 쌍 기록 연결을 DB가 강제하게 한다.
alter table transactions
    add constraint ck_transactions_amount_positive check (amount > 0),
    add constraint fk_transactions_counterpart foreign key (counterpart_id) references transactions (id)
        on delete restrict;
