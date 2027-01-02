package com.example.ledger.account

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
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import kotlin.test.assertEquals

// 잔액이 Long 범위를 벗어날 때의 응답과, 먼저 바뀐 상대 계좌의 잔액까지 롤백되는지 확인한다.
// @Transactional을 붙이면 서비스가 테스트 트랜잭션에 합류해 롤백 결과를 커밋된 DB 값으로 확인할 수 없으므로 붙이지 않는다.
@SpringBootTest
@AutoConfigureMockMvc
class BalanceOutOfRangeTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var transactionRepository: TransactionRepository

    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.deleteAllTransactions()
        accountRepository.deleteAllUserAccounts()
        jdbcTemplate.resetSystemAccountBalance()
        // 계좌가 회원을 참조하므로(FK) 계좌를 지운 뒤 회원을 지운다
        memberRepository.deleteAllInBatch()
    }

    private fun createAccount() = accountService.create(memberRepository.saveOwner()).id!!

    private fun balanceOf(id: Long) = accountRepository.findById(id).get().balance

    private fun request(
        path: String,
        memberId: Long,
        body: String,
    ): ResultActions =
        mockMvc.perform(
            post(path)
                .header(MEMBER_ID_HEADER, memberId)
                .header(IDEMPOTENCY_KEY_HEADER, newIdempotencyKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
        )

    private fun deposit(
        id: Long,
        amount: Long,
    ) = request("/accounts/$id/deposit", accountRepository.ownerIdOf(id), """{"amount": $amount}""")

    @Test
    fun `입금으로 USER 잔액이 범위를 벗어나면 409이고 잔액과 거래 기록은 그대로다`() {
        val id = createAccount()
        deposit(id, 1).andExpect(status().isCreated)

        deposit(id, Long.MAX_VALUE)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.message").value("잔액 계산 결과가 허용 범위를 벗어났습니다."))

        assertEquals(1, balanceOf(id))
        assertEquals(-1, accountRepository.systemAccount().balance)
        assertEquals(2, transactionRepository.count())
    }

    @Test
    fun `이체로 받는 계좌의 잔액이 범위를 벗어나면 409이고 보내는 계좌의 출금도 롤백된다`() {
        val from = createAccount()
        val to = createAccount()
        deposit(from, 1).andExpect(status().isCreated)
        deposit(to, Long.MAX_VALUE).andExpect(status().isCreated)

        request(
            "/transfers",
            accountRepository.ownerIdOf(from),
            """{"fromAccountId": $from, "toAccountId": $to, "amount": 1}""",
        ).andExpect(status().isConflict)
            .andExpect(jsonPath("$.message").value("잔액 계산 결과가 허용 범위를 벗어났습니다."))

        assertEquals(1, balanceOf(from))
        assertEquals(Long.MAX_VALUE, balanceOf(to))
        assertEquals(4, transactionRepository.count())
    }

    @Test
    fun `입금으로 SYSTEM 잔액이 범위를 벗어나면 500이고 USER 계좌의 입금도 롤백된다`() {
        val a = createAccount()
        val b = createAccount()
        deposit(a, Long.MAX_VALUE).andExpect(status().isCreated)

        // SYSTEM 잔액은 -Long.MAX_VALUE이므로 1원까지만 더 출금할 수 있다
        deposit(b, 2)
            .andExpect(status().isInternalServerError)
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.message").value("서버 오류가 발생했습니다."))

        assertEquals(0, balanceOf(b))
        assertEquals(-Long.MAX_VALUE, accountRepository.systemAccount().balance)
        assertEquals(2, transactionRepository.count())
    }
}
