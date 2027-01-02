package com.example.ledger.common

class InsufficientBalanceException(
    balance: Long,
    amount: Long,
) : RuntimeException("잔액이 부족합니다. (잔액: $balance, 요청: $amount)")

// USER 계좌의 잔액이 Long 범위를 벗어날 때 던진다.
// 이체에서는 받는 사람의 계좌에서 발생하므로, 다른 회원의 잔액이 드러나지 않도록 메시지에 잔액을 넣지 않는다.
class BalanceOutOfRangeException : RuntimeException("잔액 계산 결과가 허용 범위를 벗어났습니다.")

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

// SYSTEM 계좌는 API로 조회하거나 입금, 출금, 이체의 대상으로 쓸 수 없다.
// 이 메시지는 서버 로그에만 남긴다. 클라이언트에는 GlobalExceptionHandler가 없는 계좌와 같은 404로 응답한다.
class SystemAccountNotAllowedException(
    val accountId: Long,
) : RuntimeException("시스템 계좌는 API로 사용할 수 없습니다. (id: $accountId)")
