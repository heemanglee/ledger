-- src/main/resources/db/migration/V1__create_accounts_and_transactions.sql을 MySQL 문법으로 옮긴 테스트 전용 스크립트다.
-- 메인 스크립트를 바꾸면 이 파일도 같이 바꾼다.

create table accounts (
    id      bigint auto_increment primary key,
    balance bigint not null
);

create table transactions (
    id            bigint auto_increment primary key,
    account_id    bigint      not null,
    type          varchar(20) not null,
    amount        bigint      not null,
    balance_after bigint      not null,
    -- MySQL에는 timestamp with time zone이 없다. Hibernate는 Instant를 UTC 값으로 저장한다.
    created_at    datetime(6) not null
);
