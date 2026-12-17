package com.example.ledger.common

class InsufficientBalanceException(
    balance: Long,
    amount: Long,
) : RuntimeException("잔액이 부족합니다. (잔액: $balance, 요청: $amount)")

class AccountNotFoundException(
    id: Long,
) : RuntimeException("계좌를 찾을 수 없습니다. (id: $id)")

class IdempotencyKeyConflictException(
    idempotencyKey: String,
) : RuntimeException("같은 Idempotency-Key로 다른 이체 요청이 이미 처리되었습니다. (key: $idempotencyKey)")
