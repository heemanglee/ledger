package com.example.ledger.transfer

import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountService
import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
import com.example.ledger.common.MEMBER_ID_HEADER
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.deleteAllTransactions
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.newIdempotencyKey
import com.example.ledger.support.ownerIdOf
import com.example.ledger.support.resetSystemAccountBalance
import com.example.ledger.support.saveOwner
import com.example.ledger.support.systemAccount
import com.example.ledger.transaction.TransactionRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull

// SYSTEM 계좌가 이체의 출금 계좌나 입금 계좌로 들어오면 거절되는지 확인한다.
// 거절된 요청이 잔액, 거래 기록, Idempotency-Key를 커밋된 DB에 남기지 않았는지 보려고 @Transactional을 붙이지 않는다.
@SpringBootTest
@AutoConfigureMockMvc
class TransferSystemAccountTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @Autowired lateinit var transactionRepository: TransactionRepository

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.deleteAllTransactions()
        // SYSTEM 계좌는 남기고 USER 계좌만 지운다
        accountRepository.deleteAllUserAccounts()
        // 입금으로 바뀐 SYSTEM 잔액을 되돌린다
        jdbcTemplate.resetSystemAccountBalance()
        memberRepository.deleteAllInBatch()
    }

    private fun createAccount(initialBalance: Long = 0): Long {
        val memberId = memberRepository.saveOwner()
        val id = accountService.create(memberId).id!!
        if (initialBalance > 0) accountService.deposit(memberId, id, initialBalance, newIdempotencyKey())
        return id
    }

    private fun transfer(
        from: Long,
        to: Long,
        amount: Long,
        idempotencyKey: String,
    ) = mockMvc.perform(
        post("/transfers")
            .header(MEMBER_ID_HEADER, accountRepository.ownerIdOf(from))
            .header(IDEMPOTENCY_KEY_HEADER, idempotencyKey)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"fromAccountId": $from, "toAccountId": $to, "amount": $amount}"""),
    )

    private fun balanceOf(id: Long) = accountRepository.findById(id).get().balance

    private fun transactionCountOf(id: Long) = transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(id).size

    @Test
    fun `USER 계좌에서 SYSTEM 계좌로 이체하면 없는 계좌와 같은 404이고 잔액, 거래 기록, Idempotency-Key가 그대로다`() {
        val user = createAccount(10_000)
        val systemId = accountRepository.systemAccount().id!!
        val key = UUID.randomUUID().toString()

        transfer(user, systemId, 3_000, key)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $systemId)"))

        assertEquals(10_000, balanceOf(user))
        // 초기 입금의 짝인 SYSTEM WITHDRAW만 반영되어 있다
        assertEquals(-10_000, balanceOf(systemId))
        // 초기 입금 1건과 그 짝 1건만 남아 있다
        assertEquals(1, transactionCountOf(user))
        assertEquals(1, transactionCountOf(systemId))
        assertNull(transactionRepository.findByAccountIdAndIdempotencyKey(user, key))

        // 키가 소비되지 않았으므로 같은 키로 USER 계좌끼리의 이체가 처음 요청으로 처리된다
        val other = createAccount()
        transfer(user, other, 3_000, key).andExpect(status().isCreated)
        assertEquals(7_000, balanceOf(user))
        assertEquals(3_000, balanceOf(other))
    }

    @Test
    fun `SYSTEM 계좌에서 USER 계좌로 이체하면 없는 계좌와 같은 404이고 잔액, 거래 기록, Idempotency-Key가 그대로다`() {
        val user = createAccount()
        val systemId = accountRepository.systemAccount().id!!
        val key = UUID.randomUUID().toString()

        // SYSTEM 계좌는 도메인 출금에서 음수 잔액을 허용하므로, API 거절이 없으면 이 이체는 성공해 버린다
        transfer(systemId, user, 3_000, key)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $systemId)"))

        assertEquals(0, balanceOf(user))
        assertEquals(0, balanceOf(systemId))
        assertEquals(0, transactionCountOf(user))
        assertEquals(0, transactionCountOf(systemId))
        assertNull(transactionRepository.findByAccountIdAndIdempotencyKey(systemId, key))
    }
}
