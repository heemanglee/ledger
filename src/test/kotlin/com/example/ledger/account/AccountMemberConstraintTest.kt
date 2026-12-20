package com.example.ledger.account

import com.example.ledger.member.MemberRepository
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertFailsWith

// 서비스의 회원 존재 확인을 거치지 않고 저장해도, DB가 소유 회원이 없는 계좌를 거절하는지 확인한다.
@SpringBootTest
@Transactional
class AccountMemberConstraintTest {
    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @Test
    fun `없는 회원 id로 계좌를 저장하면 FK 제약에 걸린다`() {
        assertFailsWith<DataIntegrityViolationException> {
            accountRepository.saveAndFlush(Account(member = memberRepository.getReferenceById(999_999L)))
        }
    }
}
