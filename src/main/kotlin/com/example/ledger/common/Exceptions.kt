package com.example.ledger.common

class InsufficientBalanceException(
    balance: Long,
    amount: Long,
) : RuntimeException("잔액이 부족합니다. (잔액: $balance, 요청: $amount)")

class AccountNotFoundException(
    id: Long,
) : RuntimeException("계좌를 찾을 수 없습니다. (id: $id)")

class MemberNotFoundException(
    id: Long,
) : RuntimeException("회원을 찾을 수 없습니다. (id: $id)")

class DuplicateEmailException(
    email: String,
) : RuntimeException("이미 사용 중인 이메일입니다. (email: $email)")

// 이체, 입금, 출금이 함께 쓴다. 같은 키로 처리된 기록이 지금 요청과 종류, 계좌, 금액 중 하나라도 다를 때 던진다.
class IdempotencyKeyConflictException(
    idempotencyKey: String,
) : RuntimeException("같은 Idempotency-Key로 다른 요청이 이미 처리되었습니다. (key: $idempotencyKey)")

// SYSTEM 계좌는 조회만 허용하고, 외부 시스템으로 입금, 출금, 이체 대상으로는 쓸 수 없다.
class SystemAccountNotAllowedException(
    accountId: Long,
) : RuntimeException("시스템 계좌는 입금, 출금, 이체 대상으로 쓸 수 없습니다. (id: $accountId)")
