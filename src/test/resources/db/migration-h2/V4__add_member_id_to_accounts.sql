-- src/main/resources/db/migration/V4__add_member_id_to_accounts.sql을 H2에서 실행하는 테스트 전용 스크립트다.
-- 메인 스크립트를 바꾸면 이 파일도 같이 바꾼다.

delete from transactions;
delete from accounts;

alter table accounts add column member_id bigint not null;

create index idx_accounts_member_id on accounts (member_id);

alter table accounts
    add constraint fk_accounts_member foreign key (member_id) references members (id);
