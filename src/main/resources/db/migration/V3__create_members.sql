create table members (
    id             bigint auto_increment primary key,
    name           varchar(100) not null,
    email          varchar(255) not null,
    email_verified boolean      not null,
    created_at     datetime(6)  not null,
    constraint uk_members_email unique (email)
) engine = InnoDB
  default charset = utf8mb4
  collate = utf8mb4_0900_ai_ci;
