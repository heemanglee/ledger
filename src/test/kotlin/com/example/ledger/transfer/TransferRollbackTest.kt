package com.example.ledger.transfer

import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountService
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.deleteAllTransactions
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.newIdempotencyKey
import com.example.ledger.support.resetSystemAccountBalance
import com.example.ledger.support.saveOwner
import com.example.ledger.transaction.Transaction
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.argThat
import org.mockito.Mockito.doThrow
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// 출금과 입금이 이미 반영된 뒤 마지막 단계(TRANSFER_IN 기록)에서 실패해도 전체가 롤백되는지 확인한다.
// @Transactional을 붙이면 서비스가 테스트 트랜잭션에 합류해 롤백 결과를 커밋된 DB 값으로 확인할 수 없으므로 붙이지 않는다.
@SpringBootTest
class TransferRollbackTest {
    @Autowired lateinit var transferService: TransferService

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    // 실제 저장은 그대로 하되 TRANSFER_IN 저장에서만 예외를 던지도록 spy로 감싼다
    @MockitoSpyBean lateinit var transactionRepository: TransactionRepository

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.deleteAllTransactions()
        // SYSTEM 계좌는 남기고 USER 계좌만 지운다
        accountRepository.deleteAllUserAccounts()
        // 입금으로 바뀐 SYSTEM 잔액을 되돌린다
        jdbcTemplate.resetSystemAccountBalance()
        // 계좌가 회원을 참조하므로(FK) 계좌를 지운 뒤 회원을 지운다
        memberRepository.deleteAllInBatch()
    }

    @Test
    fun `TRANSFER_IN 기록 저장이 실패하면 출금과 입금, TRANSFER_OUT 기록까지 모두 롤백된다`() {
        val memberId = memberRepository.saveOwner()
        val a = accountService.create(memberId).id!!
        val b = accountService.create(memberRepository.saveOwner()).id!!
        accountService.deposit(memberId, a, 10_000, newIdempotencyKey())

        // 리포지토리는 인터페이스 프록시라 callRealMethod()를 쓸 수 없다.
        // TRANSFER_IN 저장에만 doThrow를 걸고, 나머지 save 호출은 spy가 실제 리포지토리로 넘기게 둔다.
        doThrow(IllegalStateException("강제 실패"))
            .`when`(transactionRepository)
            .save(argThat<Transaction> { it != null && it.type == TransactionType.TRANSFER_IN })

        assertFailsWith<IllegalStateException> {
            transferService.transfer(memberId, a, b, 3_000, UUID.randomUUID().toString())
        }

        assertEquals(10_000, accountRepository.findById(a).get().balance)
        assertEquals(0, accountRepository.findById(b).get().balance)
        val transferOuts =
            transactionRepository.findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(a, TransactionType.TRANSFER_OUT)
        assertEquals(0, transferOuts.size)
    }
}
