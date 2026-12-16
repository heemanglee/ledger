package com.example.ledger.common

class InsufficientBalanceException(
    balance: Long,
    amount: Long,
) : RuntimeException("잔액이 부족합니다. (잔액: $balance, 요청: $amount)")

class AccountNotFoundException(
    id: Long,
) : RuntimeException("계좌를 찾을 수 없습니다. (id: $id)")
