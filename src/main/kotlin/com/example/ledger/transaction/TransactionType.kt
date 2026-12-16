package com.example.ledger.transaction

enum class TransactionType {
    DEPOSIT,
    WITHDRAW,

    // 이체는 보내는 계좌와 받는 계좌에 각각 한 건씩 기록된다.
    // 일반 입출금과 구분해야 type 필터로 이체 내역만 따로 조회할 수 있다.
    TRANSFER_OUT,
    TRANSFER_IN,
}
