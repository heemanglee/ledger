package com.example.ledger.common

// Swagger UI와 OpenAPI 스펙에 보여줄 성공 응답 예시다. 실제 응답에는 쓰이지 않는다.
// 회원 1이 계좌 2와 3을 가지고, 계좌 2에 1000원 입금, 300원 출금, 회원 2의 계좌 4로 200원 이체한 흐름으로 값을 맞췄다.
// 거래 id가 2, 4로 건너뛰는 이유는 입금과 출금마다 SYSTEM 계좌의 기록이 먼저 저장되기 때문이다.
// 응답 DTO의 필드를 바꾸면 함께 수정한다.

const val EXAMPLE_MEMBER = """
{
  "id": 1,
  "name": "홍길동",
  "email": "hong@example.com",
  "emailVerified": true,
  "createdAt": "2026-12-29T07:00:00Z"
}
"""

const val EXAMPLE_ACCOUNT_CREATED = """
{
  "id": 2,
  "type": "USER",
  "memberId": 1,
  "balance": 0
}
"""

const val EXAMPLE_ACCOUNT = """
{
  "id": 2,
  "type": "USER",
  "memberId": 1,
  "balance": 500
}
"""

const val EXAMPLE_MEMBER_ACCOUNTS = """
[
  {"id": 2, "type": "USER", "memberId": 1, "balance": 500},
  {"id": 3, "type": "USER", "memberId": 1, "balance": 0}
]
"""

const val EXAMPLE_DEPOSIT = """
{
  "id": 2,
  "accountId": 2,
  "type": "DEPOSIT",
  "amount": 1000,
  "balanceAfter": 1000,
  "createdAt": "2026-12-29T07:10:00Z"
}
"""

const val EXAMPLE_WITHDRAW = """
{
  "id": 4,
  "accountId": 2,
  "type": "WITHDRAW",
  "amount": 300,
  "balanceAfter": 700,
  "createdAt": "2026-12-29T07:20:00Z"
}
"""

const val EXAMPLE_ACCOUNT_TRANSACTIONS = """
[
  {"id": 5, "accountId": 2, "type": "TRANSFER_OUT", "amount": 200, "balanceAfter": 500, "createdAt": "2026-12-29T07:30:00Z"},
  {"id": 4, "accountId": 2, "type": "WITHDRAW", "amount": 300, "balanceAfter": 700, "createdAt": "2026-12-29T07:20:00Z"},
  {"id": 2, "accountId": 2, "type": "DEPOSIT", "amount": 1000, "balanceAfter": 1000, "createdAt": "2026-12-29T07:10:00Z"}
]
"""

const val EXAMPLE_TRANSFER = """
{
  "transferOut": {"id": 5, "accountId": 2, "type": "TRANSFER_OUT", "amount": 200, "balanceAfter": 500, "createdAt": "2026-12-29T07:30:00Z"},
  "transferIn": {"id": 6, "accountId": 4, "type": "TRANSFER_IN", "amount": 200, "balanceAfter": 200, "createdAt": "2026-12-29T07:30:00Z"}
}
"""
