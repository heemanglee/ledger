-- 계좌 유형(USER, SYSTEM)을 추가하고, 은행 자체의 시스템 계좌를 1개 심는다.
-- TransactionType과 같은 이유로 MySQL 네이티브 enum 타입 대신 varchar로 둔다.
-- 기존 계좌는 모두 회원이 개설한 계좌이므로 USER로 백필한다.
-- default는 기존 레코드를 채우는 데만 쓰고 바로 지운다. 이후 insert는 type을 반드시 지정해야 한다.
alter table accounts add column type varchar(20) not null default 'USER';
alter table accounts alter column type drop default;

-- SYSTEM 계좌는 소유 회원이 없으므로 member_id를 nullable로 바꾼다.
-- fk_accounts_member와 idx_accounts_member_id는 그대로 유지된다.
alter table accounts modify column member_id bigint null;

alter table accounts
    add constraint ck_accounts_type check (type in ('USER', 'SYSTEM'));

-- USER 계좌는 소유 회원이 반드시 있고, SYSTEM 계좌는 소유 회원이 없다.
alter table accounts
    add constraint ck_accounts_member_by_type check (
        (type = 'USER' and member_id is not null)
            or (type = 'SYSTEM' and member_id is null)
        );

-- 시스템 계좌는 이 마이그레이션으로만 만든다. 애플리케이션 코드와 API에는 SYSTEM 계좌를 만드는 경로가 없다.
insert into accounts (balance, type, member_id) values (0, 'SYSTEM', null);
