package com.example.ledger.account

enum class AccountType {
    // 회원이 API로 개설한 계좌. 소유 회원이 반드시 있다.
    USER,

    // 은행 자체의 계좌. Flyway 마이그레이션(V5)이 심은 레코드로만 존재한다.
    SYSTEM,
}
