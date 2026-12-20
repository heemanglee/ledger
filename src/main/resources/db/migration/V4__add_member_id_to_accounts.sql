-- 모든 계좌는 소유 회원이 있어야 하므로 accounts에 member_id를 not null로 추가하고 members(id)를 참조하게 한다.
-- V3 기준으로 accounts 테이블에 member_id가 없는 레코드가 있을 수 있어 데이터를 모두 지운다.
-- transactions.account_id에는 FK가 없으므로, 계좌만 지우면 거래 기록이 남는다. 거래 기록을 먼저 지운다.
delete from transactions;
delete from accounts;

alter table accounts add column member_id bigint not null;

-- 회원별 계좌 목록 조회(GET /members/{id}/accounts)에 쓰는 인덱스다. FK도 이 인덱스를 사용한다.
create index idx_accounts_member_id on accounts (member_id);

alter table accounts
    add constraint fk_accounts_member foreign key (member_id) references members (id);
