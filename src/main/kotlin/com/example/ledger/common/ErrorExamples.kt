package com.example.ledger.common

// Swagger UI와 OpenAPI 스펙에 보여줄 오류 응답 예시다. 실제 응답에는 쓰이지 않는다.
// 문구는 Exceptions.kt와 GlobalExceptionHandler, AmountLimit.kt의 메시지를 옮긴 것이므로, 메시지를 바꾸면 함께 수정한다.

const val EXAMPLE_TYPE_MISMATCH = """
{
  "status": 400,
  "message": "잘못된 요청 값입니다. (id: abc)"
}
"""

const val EXAMPLE_NOT_READABLE = """
{
  "status": 400,
  "message": "요청 본문을 읽을 수 없습니다. JSON 형식과 필드 타입을 확인해 주세요."
}
"""

const val EXAMPLE_AMOUNT_OUT_OF_RANGE = """
{
  "status": 400,
  "message": "금액은 1원 이상 1억원 이하여야 합니다. (요청: 100000001)"
}
"""

const val EXAMPLE_MEMBER_NOT_FOUND = """
{
  "status": 404,
  "message": "회원을 찾을 수 없습니다. (id: 999999)"
}
"""

const val EXAMPLE_ACCOUNT_NOT_FOUND = """
{
  "status": 404,
  "message": "계좌를 찾을 수 없습니다. (id: 999999)"
}
"""

const val EXAMPLE_DUPLICATE_EMAIL = """
{
  "status": 409,
  "message": "이미 사용 중인 이메일입니다. (email: hong@example.com)"
}
"""

const val EXAMPLE_INSUFFICIENT_BALANCE = """
{
  "status": 409,
  "message": "잔액이 부족합니다. (잔액: 1000, 요청: 5000)"
}
"""

const val EXAMPLE_BALANCE_OUT_OF_RANGE = """
{
  "status": 409,
  "message": "잔액 계산 결과가 허용 범위를 벗어났습니다."
}
"""

const val EXAMPLE_IDEMPOTENCY_KEY_CONFLICT = """
{
  "status": 409,
  "message": "같은 Idempotency-Key로 다른 요청이 이미 처리되었습니다. (key: test-1)"
}
"""
