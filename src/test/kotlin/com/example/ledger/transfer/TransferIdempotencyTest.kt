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
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import com.fasterxml.jackson.databind.ObjectMapper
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
import java.util.UUID
import kotlin.test.assertEquals

// 순차 요청에서의 이체 멱등성을 검증한다.
@SpringBootTest
@AutoConfigureMockMvc
class TransferIdempotencyTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var objectMapper: ObjectMapper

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
        // 계좌가 회원을 참조하므로(FK) 계좌를 지운 뒤 회원을 지운다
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
        idempotencyKey: String?,
        memberId: Long = accountRepository.ownerIdOf(from),
    ): ResultActions {
        val request =
            post("/transfers")
                .header(MEMBER_ID_HEADER, memberId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"fromAccountId": $from, "toAccountId": $to, "amount": $amount}""")
        idempotencyKey?.let { request.header(IDEMPOTENCY_KEY_HEADER, it) }
        return mockMvc.perform(request)
    }

    private fun balanceOf(id: Long) = accountRepository.findById(id).get().balance

    private fun countOf(
        accountId: Long,
        type: TransactionType,
    ) = transactionRepository.findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(accountId, type).size

    @Test
    fun `같은 키로 같은 이체를 두 번 요청하면 이체는 한 번만 실행되고 두 응답이 같다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val key = UUID.randomUUID().toString()

        val first =
            transfer(a, b, 3_000, key)
                .andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString
        val second =
            transfer(a, b, 3_000, key)
                .andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString

        // 문자열 비교는 필드 순서에 영향을 받으므로 JSON 트리로 비교한다
        assertEquals(objectMapper.readTree(first), objectMapper.readTree(second))
        assertEquals(7_000, balanceOf(a))
        assertEquals(3_000, balanceOf(b))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
        assertEquals(1, countOf(b, TransactionType.TRANSFER_IN))

        // 키는 TRANSFER_OUT에만, OUT의 id는 TRANSFER_IN에만 저장된다
        val out = transactionRepository.findByAccountIdAndIdempotencyKey(a, key)!!
        val inn = transactionRepository.findByCounterpartId(out.id!!)!!
        assertEquals(null, out.counterpartId)
        assertEquals(out.id, inn.counterpartId)
        assertEquals(null, inn.idempotencyKey)
        assertEquals(b, inn.accountId)
    }

    @Test
    fun `다른 회원이 이미 처리된 이체와 같은 요청을 보내면 처음 기록을 받지 못하고 404`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val key = UUID.randomUUID().toString()
        transfer(a, b, 3_000, key).andExpect(status().isCreated)

        // 소유주 검증이 키 조회보다 늦으면 201과 함께 남의 이체 기록을 받는다
        transfer(a, b, 3_000, key, memberId = accountRepository.ownerIdOf(b))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $a)"))
    }

    @Test
    fun `같은 키로 금액이 다른 이체를 요청하면 409로 거절되고 이체는 실행되지 않는다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val key = UUID.randomUUID().toString()

        transfer(a, b, 3_000, key).andExpect(status().isCreated)
        transfer(a, b, 5_000, key)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.status").value(409))

        assertEquals(7_000, balanceOf(a))
        assertEquals(3_000, balanceOf(b))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
    }

    @Test
    fun `같은 키로 입금 계좌가 다른 이체를 요청하면 409로 거절된다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val c = createAccount()
        val key = UUID.randomUUID().toString()

        transfer(a, b, 3_000, key).andExpect(status().isCreated)
        transfer(a, c, 3_000, key).andExpect(status().isConflict)

        assertEquals(7_000, balanceOf(a))
        assertEquals(0, balanceOf(c))
    }

    @Test
    fun `다른 키로 같은 이체를 두 번 요청하면 두 건 모두 처리된다`() {
        val a = createAccount(10_000)
        val b = createAccount()

        transfer(a, b, 3_000, UUID.randomUUID().toString()).andExpect(status().isCreated)
        transfer(a, b, 3_000, UUID.randomUUID().toString()).andExpect(status().isCreated)

        assertEquals(4_000, balanceOf(a))
        assertEquals(6_000, balanceOf(b))
        assertEquals(2, countOf(a, TransactionType.TRANSFER_OUT))
        assertEquals(2, countOf(b, TransactionType.TRANSFER_IN))
    }

    @Test
    fun `Idempotency-Key 헤더가 없으면 400이고 이체는 실행되지 않는다`() {
        val a = createAccount(10_000)
        val b = createAccount()

        transfer(a, b, 3_000, null)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("Idempotency-Key 헤더가 필요합니다."))

        assertEquals(10_000, balanceOf(a))
        assertEquals(0, countOf(a, TransactionType.TRANSFER_OUT))
    }
}
