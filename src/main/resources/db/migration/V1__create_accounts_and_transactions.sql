create table accounts (
    id      bigint auto_increment primary key,
    balance bigint not null
) engine = InnoDB
  default charset = utf8mb4
  collate = utf8mb4_0900_ai_ci;

create table transactions (
    id            bigint auto_increment primary key,
    account_id    bigint      not null,
    -- MySQL 네이티브 enum 타입을 쓰면 TransactionType에 상수를 추가할 때마다 컬럼 정의를 바꿔야 하므로 varchar로 둔다
    type          varchar(20) not null,
    amount        bigint      not null,
    balance_after bigint      not null,
    -- MySQL에는 timestamp with time zone이 없다. Hibernate는 Instant를 UTC 값으로 저장한다.
    created_at    datetime(6) not null
) engine = InnoDB
  default charset = utf8mb4
  collate = utf8mb4_0900_ai_ci;
