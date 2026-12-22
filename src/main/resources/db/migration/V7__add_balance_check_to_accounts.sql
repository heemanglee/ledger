-- USER 계좌의 잔액은 0 이상이어야 하고, SYSTEM 계좌는 음수 잔액을 허용한다.
alter table accounts
    add constraint ck_accounts_balance_by_type check (type = 'SYSTEM' or balance >= 0);
