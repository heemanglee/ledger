package com.example.ledger.common

// 인증 게이트웨이가 토큰을 검증한 뒤 회원 id를 담아 보내는 헤더다. ledger는 이 값을 다시 인증하지 않는다.
const val MEMBER_ID_HEADER = "X-Member-Id"
