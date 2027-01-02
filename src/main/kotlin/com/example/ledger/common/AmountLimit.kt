package com.example.ledger.common

// 출금과 이체의 1회 금액 범위다. 모든 고객에게 똑같이 적용하고, 입금에는 적용하지 않는다.
const val MIN_AMOUNT_PER_TRANSACTION = 1L
const val MAX_AMOUNT_PER_TRANSACTION = 100_000_000L

const val AMOUNT_LIMIT_RULE = "금액은 1원 이상 1억원 이하여야 합니다."

// ${validatedValue}는 Hibernate Validator가 요청으로 들어온 값으로 바꾼다.
const val AMOUNT_LIMIT_MESSAGE = "$AMOUNT_LIMIT_RULE (요청: \${validatedValue})"
