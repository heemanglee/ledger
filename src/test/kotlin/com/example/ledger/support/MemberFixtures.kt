package com.example.ledger.support

import com.example.ledger.member.Member
import com.example.ledger.member.MemberRepository
import java.util.UUID

/**
 * 계좌는 소유 회원이 있어야 저장되므로(accounts.member_id FK), 계좌를 만드는 테스트가 소유 회원을 먼저 저장할 때 쓴다.
 * members.email에 unique 제약이 있어서 호출할 때마다 다른 이메일을 쓴다.
 */
fun MemberRepository.saveOwner(): Long =
    save(Member(name = "소유자", email = "owner-${UUID.randomUUID()}@example.com", emailVerified = true)).id!!
