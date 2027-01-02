package com.example.ledger.transaction

import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountService
import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
import com.example.ledger.common.MEMBER_ID_HEADER
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.assertLedgerConsistent
import com.example.ledger.support.deleteAllTransactions
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.newIdempotencyKey
import com.example.ledger.support.ownerIdOf
import com.example.ledger.support.readLedger
import com.example.ledger.support.resetSystemAccountBalance
import com.example.ledger.support.saveOwner
import com.example.ledger.support.systemAccount
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val CREATED = 201
private const val BAD_REQUEST = 400
private const val NOT_FOUND = 404
private const val CONFLICT = 409

// 거래 기록만으로 모든 계좌 잔액을 다시 계산할 수 있고, 돈이 새로 생기거나 사라지지 않는지 원장 전체에서 확인한다.
// 요청마다 실제로 커밋되거나 롤백된 DB 값을 읽어야 하므로 @Transactional을 붙이지 않는다.
@SpringBootTest
@AutoConfigureMockMvc
class LedgerVerificationTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    // 원장 전체를 검증하므로, 다른 테스트가 남긴 기록이 있으면 시나리오를 실행하기 전에 실패하게 한다.
    @BeforeEach
    fun ledgerStartsEmpty() {
        val ledger = jdbcTemplate.readLedger()
        assertEquals(emptyList(), ledger.transactions)
        assertEquals(listOf(0L), ledger.accounts.map { it.balance }, "SYSTEM 계좌 1개만 잔액 0으로 있어야 한다")
    }

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.deleteAllTransactions()
        accountRepository.deleteAllUserAccounts()
        jdbcTemplate.resetSystemAccountBalance()
        memberRepository.deleteAllInBatch()
    }

    private fun createAccount(): Long = accountService.create(memberRepository.saveOwner()).id!!

    // accountId 계좌(이체는 출금 계좌)의 소유주로 요청한다. key가 null이면 Idempotency-Key 헤더를 넣지 않는다
    private fun send(
        accountId: Long,
        path: String,
        body: String,
        key: String?,
    ): MockHttpServletResponse {
        val request =
            post(path)
                .header(MEMBER_ID_HEADER, accountRepository.ownerIdOf(accountId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
        key?.let { request.header(IDEMPOTENCY_KEY_HEADER, it) }
        return mockMvc.perform(request).andReturn().response
    }

    private fun deposit(
        id: Long,
        amount: Long,
        key: String? = newIdempotencyKey(),
    ) = send(id, "/accounts/$id/deposit", """{"amount": $amount}""", key)

    private fun withdraw(
        id: Long,
        amount: Long,
        key: String? = newIdempotencyKey(),
    ) = send(id, "/accounts/$id/withdraw", """{"amount": $amount}""", key)

    private fun transfer(
        from: Long,
        to: Long,
        amount: Long,
        key: String? = newIdempotencyKey(),
    ) = send(from, "/transfers", """{"fromAccountId": $from, "toAccountId": $to, "amount": $amount}""", key)

    private fun assertCreated(response: MockHttpServletResponse) =
        assertEquals(CREATED, response.status, response.contentAsString)

    /** 거절된 요청 전후로 모든 계좌와 거래 기록이 같고(기록 건수 포함), 원장 검증도 통과하는지 확인한다. */
    private fun assertRejectedWithoutChange(
        status: Int,
        request: () -> MockHttpServletResponse,
    ) {
        val before = jdbcTemplate.readLedger()
        val response = request()
        assertEquals(status, response.status, response.contentAsString)
        assertEquals(before, jdbcTemplate.assertLedgerConsistent())
    }

    // ---- 성공한 거래 ----

    @Test
    fun `입금, 출금, 이체를 섞어 실행하면 거래 기록만으로 모든 계좌 잔액을 다시 계산할 수 있다`() {
        val a = createAccount()
        val b = createAccount()
        val c = createAccount()
        // 거래가 없는 계좌는 기록의 합과 잔액이 모두 0이어야 한다
        val unused = createAccount()

        assertCreated(deposit(a, 10_000))
        assertCreated(transfer(a, b, 3_000))
        assertCreated(deposit(c, 5_000))
        assertCreated(withdraw(b, 1_000))
        // id가 큰 계좌에서 작은 계좌로 이체한다
        assertCreated(transfer(c, a, 2_500))
        // 전액 출금해 잔액을 0으로 만든 뒤 다시 이체받는다
        assertCreated(withdraw(b, 2_000))
        assertCreated(transfer(a, b, 500))

        val ledger = jdbcTemplate.assertLedgerConsistent()

        assertEquals(listOf(9_000L, 500L, 2_500L, 0L), listOf(a, b, c, unused).map { ledger.balanceOf(it) })
        // 외부에서 들어온 15,000원에서 나간 3,000원을 뺀 금액만큼 음수다
        assertEquals(-12_000, ledger.systemBalance())
        // 거래 7건이 각각 2건씩 기록된다
        assertEquals(14, ledger.transactions.size)
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 2, 3])
    fun `입금, 출금, 이체를 어떤 순서로 섞어도 매 요청 뒤 원장 검증이 성립한다`(seed: Int) {
        // seed를 고정했으므로 실행할 때마다 같은 순서와 금액으로 요청한다
        val random = Random(seed)
        val ids = List(4) { createAccount() }
        // 원장과 따로 계산한 기대 잔액. 요청이 성공해야 하는지도 이 값으로 정한다.
        val expected = ids.associateWith { 0L }.toMutableMap()
        val outcomes = mutableSetOf<Pair<String, Int>>()
        var createdCount = 0

        repeat(60) {
            val (from, to) = ids.shuffled(random)
            val amount = random.nextLong(1, 5_001)
            val operation = listOf("입금", "출금", "이체").random(random)
            val status = if (operation == "입금" || expected.getValue(from) >= amount) CREATED else CONFLICT

            val response =
                when (operation) {
                    "입금" -> deposit(from, amount)
                    "출금" -> withdraw(from, amount)
                    else -> transfer(from, to, amount)
                }
            assertEquals(status, response.status, response.contentAsString)

            if (status == CREATED) {
                createdCount++
                expected.compute(from) { _, balance -> balance!! + if (operation == "입금") amount else -amount }
                if (operation == "이체") expected.compute(to) { _, balance -> balance!! + amount }
            }
            outcomes += operation to status

            val ledger = jdbcTemplate.assertLedgerConsistent()
            assertEquals(expected, ids.associateWith { ledger.balanceOf(it) })
            assertEquals(createdCount * 2, ledger.transactions.size)
        }

        // 세 종류의 성공과 잔액 부족이 모두 실행된 시나리오인지 확인한다
        val required =
            setOf("입금" to CREATED, "출금" to CREATED, "이체" to CREATED, "출금" to CONFLICT, "이체" to CONFLICT)
        assertTrue(outcomes.containsAll(required), "실행되지 않은 경우가 있다: ${required - outcomes}")
    }

    // ---- 거절된 요청 ----

    @Test
    fun `잔액 부족으로 거절된 출금과 이체는 원장을 바꾸지 않는다`() {
        val a = createAccount()
        val b = createAccount()
        assertCreated(deposit(a, 10_000))
        assertCreated(transfer(a, b, 4_000))

        assertRejectedWithoutChange(CONFLICT) { withdraw(a, 6_001) }
        assertRejectedWithoutChange(CONFLICT) { transfer(a, b, 6_001) }
        assertRejectedWithoutChange(CONFLICT) { transfer(b, a, 4_001) }
    }

    @Test
    fun `SYSTEM 계좌가 대상이라 거절된 입금, 출금, 이체는 원장을 바꾸지 않는다`() {
        val user = createAccount()
        val system = accountRepository.systemAccount().id!!
        assertCreated(deposit(user, 10_000))

        assertRejectedWithoutChange(NOT_FOUND) { deposit(system, 1_000) }
        assertRejectedWithoutChange(NOT_FOUND) { withdraw(system, 1_000) }
        assertRejectedWithoutChange(NOT_FOUND) { transfer(user, system, 1_000) }
        assertRejectedWithoutChange(NOT_FOUND) { transfer(system, user, 1_000) }
    }

    @Test
    fun `Idempotency-Key가 없어 거절된 입금, 출금, 이체는 원장을 바꾸지 않는다`() {
        val a = createAccount()
        val b = createAccount()
        assertCreated(deposit(a, 10_000))

        assertRejectedWithoutChange(BAD_REQUEST) { deposit(a, 1_000, key = null) }
        assertRejectedWithoutChange(BAD_REQUEST) { withdraw(a, 1_000, key = null) }
        assertRejectedWithoutChange(BAD_REQUEST) { transfer(a, b, 1_000, key = null) }
    }

    @Test
    fun `같은 Idempotency-Key로 금액만 바꿔 거절된 입금, 출금, 이체는 원장을 바꾸지 않는다`() {
        val a = createAccount()
        val b = createAccount()
        assertCreated(deposit(a, 10_000, "deposit-key"))
        assertCreated(withdraw(a, 1_000, "withdraw-key"))
        assertCreated(transfer(a, b, 2_000, "transfer-key"))

        assertRejectedWithoutChange(CONFLICT) { deposit(a, 10_001, "deposit-key") }
        assertRejectedWithoutChange(CONFLICT) { withdraw(a, 1_001, "withdraw-key") }
        assertRejectedWithoutChange(CONFLICT) { transfer(a, b, 2_001, "transfer-key") }
    }

    @Test
    fun `금액이나 계좌가 잘못되어 거절된 요청은 원장을 바꾸지 않는다`() {
        val a = createAccount()
        val b = createAccount()
        val missing = 999_999L
        assertCreated(deposit(a, 10_000))

        assertRejectedWithoutChange(BAD_REQUEST) { deposit(a, 0) }
        assertRejectedWithoutChange(BAD_REQUEST) { withdraw(a, -1) }
        assertRejectedWithoutChange(BAD_REQUEST) { transfer(a, b, 0) }
        assertRejectedWithoutChange(BAD_REQUEST) { transfer(a, a, 1_000) }
        assertRejectedWithoutChange(NOT_FOUND) { deposit(missing, 1_000) }
        assertRejectedWithoutChange(NOT_FOUND) { transfer(a, missing, 1_000) }
    }

    // ---- 멱등 재요청 ----

    @Test
    fun `같은 Idempotency-Key로 입금, 출금, 이체를 다시 요청해도 원장이 바뀌지 않는다`() {
        val a = createAccount()
        val b = createAccount()
        // 마지막 출금 뒤 a의 잔액은 0이다. 재요청이 새 거래로 처리되면 출금과 이체는 잔액 부족으로 실패한다.
        val requests =
            listOf(
                { deposit(a, 10_000, "deposit-key") },
                { transfer(a, b, 3_000, "transfer-key") },
                { withdraw(a, 7_000, "withdraw-key") },
            )
        val firstResponses = requests.map { request -> request().also { assertCreated(it) }.contentAsString }
        val before = jdbcTemplate.assertLedgerConsistent()
        assertEquals(6, before.transactions.size)

        requests.zip(firstResponses).forEach { (request, firstResponse) ->
            val retried = request()
            assertCreated(retried)
            assertEquals(firstResponse, retried.contentAsString)
            assertEquals(before, jdbcTemplate.assertLedgerConsistent())
        }
    }
}
