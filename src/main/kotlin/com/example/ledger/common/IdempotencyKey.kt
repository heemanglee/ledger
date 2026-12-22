package com.example.ledger.common

// 이체, 입금, 출금이 같은 헤더로 멱등성 키를 받는다.
const val IDEMPOTENCY_KEY_HEADER = "Idempotency-Key"

// transactions.idempotency_key 컬럼은 varchar(255)이다
const val MAX_IDEMPOTENCY_KEY_LENGTH = 255

/** 키 형식이 맞지 않으면 IllegalArgumentException을 던지고, GlobalExceptionHandler가 400으로 응답한다. */
fun validateIdempotencyKey(idempotencyKey: String) {
    require(idempotencyKey.isNotBlank()) { "Idempotency-Key는 필수 값입니다." }
    require(idempotencyKey.length <= MAX_IDEMPOTENCY_KEY_LENGTH) {
        "Idempotency-Key는 ${MAX_IDEMPOTENCY_KEY_LENGTH}자 이하여야 합니다."
    }
}
