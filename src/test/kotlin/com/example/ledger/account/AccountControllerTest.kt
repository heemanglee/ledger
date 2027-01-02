package com.example.ledger.account

import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
import com.example.ledger.common.MEMBER_ID_HEADER
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.newIdempotencyKey
import com.example.ledger.support.ownerIdOf
import com.example.ledger.support.saveOwner
import com.example.ledger.support.systemAccount
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import com.fasterxml.jackson.databind.ObjectMapper
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertEquals
import kotlin.test.assertNull

// @WebMvcTest + Mock 서비스 대신 @SpringBootTest를 쓴다.
// 컨트롤러 → 서비스 → JPA → MySQL까지 실제로 거쳐서, 예외 매핑(409/404/400)과 저장 결과를 함께 검증하려는 목적이다.
// MockMvc 요청은 테스트와 같은 스레드에서 실행되므로 @Transactional 롤백으로 테스트 간 데이터가 정리된다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AccountControllerTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var objectMapper: ObjectMapper

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var transactionRepository: TransactionRepository

    private val missingId = 999_999L

    // 각 테스트가 독립적으로 계좌를 만든다. 다른 테스트가 만든 id에 기대지 않기 위해서다.
    private fun createAccount(): Long {
        val body =
            mockMvc
                .perform(post("/accounts").header(MEMBER_ID_HEADER, memberRepository.saveOwner()))
                .andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString
        return objectMapper.readTree(body)["id"].asLong()
    }

    // 아래 요청 함수는 memberId를 지정하지 않으면 계좌의 소유주로 요청한다.

    private fun getAccount(
        id: Long,
        memberId: Long = accountRepository.ownerIdOf(id),
    ) = mockMvc.perform(get("/accounts/$id").header(MEMBER_ID_HEADER, memberId))

    private fun getTransactions(
        id: Long,
        type: String? = null,
        memberId: Long = accountRepository.ownerIdOf(id),
    ): ResultActions {
        val request = get("/accounts/$id/transactions").header(MEMBER_ID_HEADER, memberId)
        type?.let { request.param("type", it) }
        return mockMvc.perform(request)
    }

    // SYSTEM 계좌는 API로 조회할 수 없으므로 Repository로 읽는다
    private fun systemBalance() = accountRepository.systemAccount().balance

    private fun amount(value: Long) = """{"amount": $value}"""

    // idempotencyKey가 null이면 헤더를 넣지 않는다
    private fun deposit(
        id: Long,
        value: Long,
        idempotencyKey: String? = newIdempotencyKey(),
        memberId: Long = accountRepository.ownerIdOf(id),
    ): ResultActions {
        val request =
            post("/accounts/$id/deposit")
                .header(MEMBER_ID_HEADER, memberId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(amount(value))
        idempotencyKey?.let { request.header(IDEMPOTENCY_KEY_HEADER, it) }
        return mockMvc.perform(request)
    }

    private fun transactionsOf(accountId: Long) =
        transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(accountId)

    // idempotencyKey가 null이면 헤더를 넣지 않는다
    private fun withdraw(
        id: Long,
        value: Long,
        idempotencyKey: String? = newIdempotencyKey(),
        memberId: Long = accountRepository.ownerIdOf(id),
    ): ResultActions {
        val request =
            post("/accounts/$id/withdraw")
                .header(MEMBER_ID_HEADER, memberId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(amount(value))
        idempotencyKey?.let { request.header(IDEMPOTENCY_KEY_HEADER, it) }
        return mockMvc.perform(request)
    }

    // ---- 계좌 생성 ----

    @Test
    fun `계좌를 생성하면 상태 코드 201과 소유 회원 id, 잔액 0을 돌려준다`() {
        val memberId = memberRepository.saveOwner()
        mockMvc
            .perform(post("/accounts").header(MEMBER_ID_HEADER, memberId))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").isNumber)
            .andExpect(jsonPath("$.type").value("USER"))
            .andExpect(jsonPath("$.memberId").value(memberId))
            .andExpect(jsonPath("$.balance").value(0))
    }

    @Test
    fun `요청 본문에 다른 회원의 memberId나 type을 넣어도 헤더의 회원이 소유한 USER 계좌가 만들어진다`() {
        // 계좌 개설은 본문을 읽지 않는다
        val memberId = memberRepository.saveOwner()
        val otherId = memberRepository.saveOwner()
        mockMvc
            .perform(
                post("/accounts")
                    .header(MEMBER_ID_HEADER, memberId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"memberId": $otherId, "type": "SYSTEM"}"""),
            ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.type").value("USER"))
            .andExpect(jsonPath("$.memberId").value(memberId))
    }

    @Test
    fun `없는 회원으로 계좌를 생성하면 404`() {
        mockMvc
            .perform(post("/accounts").header(MEMBER_ID_HEADER, missingId))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("회원을 찾을 수 없습니다. (id: $missingId)"))
    }

    // ---- 입금 ----

    @Test
    fun `입금 성공`() {
        val id = createAccount()
        deposit(id, 10_000)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.accountId").value(id))
            .andExpect(jsonPath("$.type").value("DEPOSIT"))
            .andExpect(jsonPath("$.amount").value(10_000))
            .andExpect(jsonPath("$.balanceAfter").value(10_000))
    }

    @Test
    fun `0 이하 금액 입금은 400이고 SYSTEM 잔액과 거래 기록은 그대로다`() {
        val id = createAccount()
        val systemId = accountRepository.systemAccount().id!!
        deposit(id, 0)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.message").value("금액은 0보다 커야 합니다."))

        assertEquals(0, systemBalance())
        assertEquals(0, transactionsOf(id).size)
        assertEquals(0, transactionsOf(systemId).size)
    }

    @Test
    fun `입금에는 1회 한도가 없어 1억원을 넘어도 성공한다`() {
        val id = createAccount()
        deposit(id, 100_000_001)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.balanceAfter").value(100_000_001))
    }

    // ---- 입금 쌍 기록 ----

    @Test
    fun `입금하면 SYSTEM WITHDRAW와 USER DEPOSIT이 쌍으로 기록되고 SYSTEM 잔액이 같은 금액만큼 줄어든다`() {
        val id = createAccount()
        val systemId = accountRepository.systemAccount().id!!

        deposit(id, 10_000).andExpect(status().isCreated)
        deposit(id, 3_000).andExpect(status().isCreated)

        // 원장 전체에서 USER 잔액 합과 SYSTEM 잔액의 합은 항상 0이다
        getAccount(id).andExpect(jsonPath("$.balance").value(13_000))
        assertEquals(-13_000, systemBalance())

        val deposits = transactionsOf(id)
        val withdraws = transactionsOf(systemId)
        assertEquals(listOf(TransactionType.DEPOSIT, TransactionType.DEPOSIT), deposits.map { it.type })
        assertEquals(listOf(TransactionType.WITHDRAW, TransactionType.WITHDRAW), withdraws.map { it.type })
        // SYSTEM WITHDRAW의 balanceAfter는 SYSTEM 계좌의 거래 직후 잔액이다
        assertEquals(listOf(-13_000L, -10_000L), withdraws.map { it.balanceAfter })

        // DEPOSIT의 counterpart_id는 같은 금액의 SYSTEM WITHDRAW를 가리키고, SYSTEM WITHDRAW에는 키와 counterpart_id가 없다
        deposits.zip(withdraws).forEach { (deposit, withdraw) ->
            assertEquals(withdraw.id, deposit.counterpartId)
            assertEquals(withdraw.amount, deposit.amount)
            assertNull(withdraw.counterpartId)
            assertNull(withdraw.idempotencyKey)
        }
    }

    // ---- 입금 멱등성 ----

    @Test
    fun `Idempotency-Key 헤더 없이 입금하면 400이고 잔액은 그대로다`() {
        val id = createAccount()
        deposit(id, 1_000, idempotencyKey = null)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("Idempotency-Key 헤더가 필요합니다."))
        getAccount(id).andExpect(jsonPath("$.balance").value(0))
    }

    @Test
    fun `빈 Idempotency-Key로 입금하면 400`() {
        val id = createAccount()
        deposit(id, 1_000, idempotencyKey = " ")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("Idempotency-Key는 필수 값입니다."))
    }

    @Test
    fun `같은 키로 같은 입금을 두 번 요청하면 한 번만 반영되고 두 응답이 같다`() {
        val id = createAccount()
        val systemId = accountRepository.systemAccount().id!!
        val key = newIdempotencyKey()

        val first =
            deposit(id, 5_000, key)
                .andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString
        val second =
            deposit(id, 5_000, key)
                .andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString

        assertEquals(objectMapper.readTree(first), objectMapper.readTree(second))
        getAccount(id).andExpect(jsonPath("$.balance").value(5_000))
        assertEquals(-5_000, systemBalance())
        assertEquals(1, transactionsOf(id).size)
        assertEquals(1, transactionsOf(systemId).size)
    }

    @Test
    fun `같은 키로 금액이 다른 입금을 요청하면 409이고 처음 입금만 남는다`() {
        val id = createAccount()
        val key = newIdempotencyKey()
        deposit(id, 5_000, key).andExpect(status().isCreated)

        deposit(id, 6_000, key)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.message").value("같은 Idempotency-Key로 다른 요청이 이미 처리되었습니다. (key: $key)"))
        getAccount(id).andExpect(jsonPath("$.balance").value(5_000))
    }

    @Test
    fun `키의 범위는 계좌별이므로 다른 계좌에는 같은 키로 입금할 수 있다`() {
        val a = createAccount()
        val b = createAccount()
        val key = newIdempotencyKey()

        deposit(a, 1_000, key).andExpect(status().isCreated)
        deposit(b, 2_000, key).andExpect(status().isCreated)

        getAccount(a).andExpect(jsonPath("$.balance").value(1_000))
        getAccount(b).andExpect(jsonPath("$.balance").value(2_000))
    }

    @Test
    fun `같은 계좌에서 이체에 쓴 키로 입금하면 409`() {
        val a = createAccount()
        val b = createAccount()
        deposit(a, 10_000).andExpect(status().isCreated)
        val key = newIdempotencyKey()
        transfer(a, b, 1_000, key).andExpect(status().isCreated)

        deposit(a, 1_000, key).andExpect(status().isConflict)
        getAccount(a).andExpect(jsonPath("$.balance").value(9_000))
    }

    @Test
    fun `같은 계좌에서 입금에 쓴 키로 이체하면 500이 아니라 409`() {
        val a = createAccount()
        val b = createAccount()
        val key = newIdempotencyKey()
        deposit(a, 10_000, key).andExpect(status().isCreated)

        // 입금 키로 찾은 DEPOSIT에는 짝인 TRANSFER_IN이 없으므로, 종류 검사가 없으면 IllegalStateException(500)이 난다
        transfer(a, b, 1_000, key).andExpect(status().isConflict)
        getAccount(a).andExpect(jsonPath("$.balance").value(10_000))
        getAccount(b).andExpect(jsonPath("$.balance").value(0))
    }

    private fun transfer(
        from: Long,
        to: Long,
        amount: Long,
        idempotencyKey: String,
    ) = mockMvc.perform(
        post("/transfers")
            .header(MEMBER_ID_HEADER, accountRepository.ownerIdOf(from))
            .contentType(MediaType.APPLICATION_JSON)
            .header(IDEMPOTENCY_KEY_HEADER, idempotencyKey)
            .content("""{"fromAccountId": $from, "toAccountId": $to, "amount": $amount}"""),
    )

    @Test
    fun `없는 계좌에 입금하면 404`() {
        deposit(missingId, 1_000)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
    }

    // ---- 출금 ----

    @Test
    fun `출금 성공`() {
        val id = createAccount()
        deposit(id, 10_000)
        withdraw(id, 3_000)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.type").value("WITHDRAW"))
            .andExpect(jsonPath("$.amount").value(3_000))
            .andExpect(jsonPath("$.balanceAfter").value(7_000))
    }

    @Test
    fun `잔액보다 많이 출금하면 409이고 USER와 SYSTEM의 잔액과 거래 기록은 변하지 않는다`() {
        val id = createAccount()
        val systemId = accountRepository.systemAccount().id!!
        deposit(id, 1_000)
        withdraw(id, 5_000)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.status").value(409))

        // 실패한 출금이 부분적으로라도 반영되지 않았는지 확인한다
        getAccount(id).andExpect(jsonPath("$.balance").value(1_000))
        assertEquals(-1_000, systemBalance())
        // 초기 입금의 쌍 기록만 있고 출금 기록은 0건이다
        assertEquals(listOf(TransactionType.DEPOSIT), transactionsOf(id).map { it.type })
        assertEquals(listOf(TransactionType.WITHDRAW), transactionsOf(systemId).map { it.type })
    }

    @Test
    fun `1원과 1억원은 출금할 수 있다`() {
        val id = createAccount()
        deposit(id, 100_000_001).andExpect(status().isCreated)

        withdraw(id, 1).andExpect(status().isCreated)
        withdraw(id, 100_000_000)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.balanceAfter").value(0))
    }

    @Test
    fun `1원 미만이거나 1억원을 넘는 출금은 400이고 기록이 남지 않는다`() {
        val id = createAccount()
        deposit(id, 200_000_000).andExpect(status().isCreated)

        listOf(-100L, 0L, 100_000_001L).forEach { value ->
            withdraw(id, value)
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("금액은 1원 이상 1억원 이하여야 합니다. (요청: $value)"))
        }

        getAccount(id).andExpect(jsonPath("$.balance").value(200_000_000))
        assertEquals(listOf(TransactionType.DEPOSIT), transactionsOf(id).map { it.type })
    }

    @Test
    fun `없는 계좌에서 출금하면 404`() {
        withdraw(missingId, 1_000).andExpect(status().isNotFound)
    }

    // ---- 출금 쌍 기록 ----

    @Test
    fun `출금하면 SYSTEM DEPOSIT과 USER WITHDRAW 2건이 쌍으로 기록된다`() {
        val id = createAccount()
        val systemId = accountRepository.systemAccount().id!!
        deposit(id, 30_000).andExpect(status().isCreated)
        val before = transactionRepository.count()
        val key = newIdempotencyKey()

        withdraw(id, 10_000, key).andExpect(status().isCreated)

        assertEquals(2, transactionRepository.count() - before)
        val userWithdraw = transactionsOf(id).single { it.type == TransactionType.WITHDRAW }
        val systemDeposit = transactionsOf(systemId).single { it.type == TransactionType.DEPOSIT }

        assertEquals(systemDeposit.id, userWithdraw.counterpartId)
        assertNull(systemDeposit.counterpartId)
        assertEquals(key, userWithdraw.idempotencyKey)
        assertNull(systemDeposit.idempotencyKey)

        assertEquals(10_000, userWithdraw.amount)
        assertEquals(10_000, systemDeposit.amount)
        assertEquals(20_000, userWithdraw.balanceAfter)
        assertEquals(-20_000, systemDeposit.balanceAfter)
        getAccount(id).andExpect(jsonPath("$.balance").value(20_000))
        assertEquals(-20_000, systemBalance())
    }

    @Test
    fun `입금 후 전액 출금하면 USER와 SYSTEM 잔액이 모두 원래대로 돌아온다`() {
        val id = createAccount()

        deposit(id, 10_000).andExpect(status().isCreated)
        withdraw(id, 10_000).andExpect(status().isCreated)

        getAccount(id).andExpect(jsonPath("$.balance").value(0))
        assertEquals(0, systemBalance())
    }

    // ---- 출금 멱등성 ----

    // 초기 입금 10,000원의 쌍 기록만 남아 있고 출금은 전혀 반영되지 않았는지 확인한다
    private fun assertOnlyInitialDeposit(id: Long) {
        val systemId = accountRepository.systemAccount().id!!
        getAccount(id).andExpect(jsonPath("$.balance").value(10_000))
        assertEquals(-10_000, systemBalance())
        assertEquals(1, transactionsOf(id).size)
        assertEquals(1, transactionsOf(systemId).size)
    }

    @Test
    fun `Idempotency-Key 헤더 없이 출금하면 400이고 기록이 남지 않는다`() {
        val id = createAccount()
        deposit(id, 10_000).andExpect(status().isCreated)
        withdraw(id, 1_000, idempotencyKey = null)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("Idempotency-Key 헤더가 필요합니다."))
        assertOnlyInitialDeposit(id)
    }

    @Test
    fun `빈 Idempotency-Key로 출금하면 400이고 기록이 남지 않는다`() {
        val id = createAccount()
        deposit(id, 10_000).andExpect(status().isCreated)
        withdraw(id, 1_000, idempotencyKey = " ")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("Idempotency-Key는 필수 값입니다."))
        assertOnlyInitialDeposit(id)
    }

    @Test
    fun `255자를 초과한 Idempotency-Key로 출금하면 400이고 기록이 남지 않는다`() {
        val id = createAccount()
        deposit(id, 10_000).andExpect(status().isCreated)
        withdraw(id, 1_000, idempotencyKey = "a".repeat(256))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("Idempotency-Key는 255자 이하여야 합니다."))
        assertOnlyInitialDeposit(id)
    }

    @Test
    fun `255자 Idempotency-Key로는 출금할 수 있다`() {
        val id = createAccount()
        deposit(id, 10_000).andExpect(status().isCreated)
        withdraw(id, 1_000, idempotencyKey = "a".repeat(255)).andExpect(status().isCreated)
    }

    @Test
    fun `같은 키로 같은 출금을 두 번 요청하면 한 번만 반영되고 두 응답이 같다`() {
        val id = createAccount()
        val systemId = accountRepository.systemAccount().id!!
        deposit(id, 10_000).andExpect(status().isCreated)
        val key = newIdempotencyKey()

        // 전액 출금이므로 재요청이 잔액 검사까지 가면 409가 난다
        val (first, second) =
            List(2) {
                withdraw(id, 10_000, key)
                    .andExpect(status().isCreated)
                    .andReturn()
                    .response.contentAsString
            }

        assertEquals(objectMapper.readTree(first), objectMapper.readTree(second))
        getAccount(id).andExpect(jsonPath("$.balance").value(0))
        assertEquals(0, systemBalance())
        // 초기 입금 1건과 출금 1건
        assertEquals(2, transactionsOf(id).size)
        assertEquals(2, transactionsOf(systemId).size)
    }

    @Test
    fun `같은 키로 금액이 다른 출금을 요청하면 409이고 처음 출금만 남는다`() {
        val id = createAccount()
        val systemId = accountRepository.systemAccount().id!!
        deposit(id, 10_000).andExpect(status().isCreated)
        val key = newIdempotencyKey()
        withdraw(id, 3_000, key).andExpect(status().isCreated)

        withdraw(id, 4_000, key)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.message").value("같은 Idempotency-Key로 다른 요청이 이미 처리되었습니다. (key: $key)"))
        getAccount(id).andExpect(jsonPath("$.balance").value(7_000))
        assertEquals(-7_000, systemBalance())
        assertEquals(2, transactionsOf(id).size)
        assertEquals(2, transactionsOf(systemId).size)
    }

    @Test
    fun `같은 계좌에서 입금에 쓴 키로 금액이 같은 출금을 요청하면 409`() {
        val id = createAccount()
        val key = newIdempotencyKey()
        deposit(id, 10_000, key).andExpect(status().isCreated)

        // 종류 검사가 없으면 출금하지 않고 DEPOSIT 기록을 출금 결과로 반환하게 된다
        withdraw(id, 10_000, key).andExpect(status().isConflict)
        assertOnlyInitialDeposit(id)
    }

    // ---- 잔액 조회 ----

    @Test
    fun `잔액 조회 성공`() {
        val id = createAccount()
        deposit(id, 5_000)
        getAccount(id)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(id))
            .andExpect(jsonPath("$.memberId").value(accountRepository.ownerIdOf(id)))
            .andExpect(jsonPath("$.balance").value(5_000))
    }

    @Test
    fun `SYSTEM 계좌는 소유 회원이 없으므로 누가 조회해도 404`() {
        val systemId = accountRepository.systemAccount().id!!
        getAccount(systemId, memberId = memberRepository.saveOwner())
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $systemId)"))
    }

    @Test
    fun `없는 계좌 조회는 404`() {
        getAccount(missingId)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $missingId)"))
    }

    // ---- 거래 기록 조회 ----

    @Test
    fun `거래 기록은 최신순으로 조회된다`() {
        val id = createAccount()
        deposit(id, 10_000)
        withdraw(id, 3_000)
        getTransactions(id)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(2)))
            // createdAt이 같을 수 있어도 id desc가 2차 정렬이라 순서가 고정된다
            .andExpect(jsonPath("$[0].type").value("WITHDRAW"))
            .andExpect(jsonPath("$[1].type").value("DEPOSIT"))
    }

    @Test
    fun `type 파라미터로 거래 종류를 필터링할 수 있다`() {
        val id = createAccount()
        deposit(id, 10_000)
        deposit(id, 2_000)
        withdraw(id, 3_000)
        getTransactions(id, type = "DEPOSIT")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(2)))
            .andExpect(
                jsonPath("$[*].type").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.`is`("DEPOSIT"))),
            )
    }

    @Test
    fun `잘못된 type 값은 400`() {
        val id = createAccount()
        getTransactions(id, type = "TRANSFER")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("잘못된 요청 값입니다. (type: TRANSFER)"))
    }

    @Test
    fun `SYSTEM 계좌의 거래 기록은 누가 조회해도 404`() {
        val systemId = accountRepository.systemAccount().id!!
        getTransactions(systemId, memberId = memberRepository.saveOwner())
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $systemId)"))
    }

    // ---- SYSTEM 계좌 입금과 출금 거절 ----

    @Test
    fun `SYSTEM 계좌에 입금하면 없는 계좌와 같은 404이고 잔액과 거래 기록은 그대로다`() {
        val systemId = accountRepository.systemAccount().id!!
        deposit(systemId, 1_000)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $systemId)"))

        assertEquals(0, systemBalance())
        assertEquals(0, transactionsOf(systemId).size)
    }

    @Test
    fun `SYSTEM 계좌에서 출금하면 없는 계좌와 같은 404이고 잔액과 거래 기록은 그대로다`() {
        val systemId = accountRepository.systemAccount().id!!
        withdraw(systemId, 1_000)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $systemId)"))

        // SYSTEM 계좌는 도메인 출금에서 음수 잔액을 허용하지만, API에서 거절되므로 잔액은 0 그대로다
        assertEquals(0, systemBalance())
        assertEquals(0, transactionsOf(systemId).size)
    }

    @Test
    fun `없는 계좌의 거래 기록 조회는 404`() {
        getTransactions(missingId).andExpect(status().isNotFound)
    }

    // ---- 소유주 검증 ----

    @Test
    fun `다른 회원의 계좌를 조회, 입금, 출금하면 없는 계좌와 같은 404이고 잔액과 거래 기록은 그대로다`() {
        val id = createAccount()
        deposit(id, 10_000).andExpect(status().isCreated)
        val otherId = memberRepository.saveOwner()

        listOf(
            getAccount(id, memberId = otherId),
            getTransactions(id, memberId = otherId),
            deposit(id, 1_000, memberId = otherId),
            withdraw(id, 1_000, memberId = otherId),
        ).forEach {
            it
                .andExpect(status().isNotFound)
                .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $id)"))
        }

        assertOnlyInitialDeposit(id)
    }

    @Test
    fun `다른 회원이 이미 처리된 입금이나 출금과 같은 요청을 보내면 처음 기록을 받지 못하고 404`() {
        val id = createAccount()
        val depositKey = newIdempotencyKey()
        val withdrawKey = newIdempotencyKey()
        deposit(id, 10_000, depositKey).andExpect(status().isCreated)
        withdraw(id, 3_000, withdrawKey).andExpect(status().isCreated)
        val otherId = memberRepository.saveOwner()

        // 소유주 검증이 키 조회보다 늦으면 201과 함께 남의 거래 기록을 받는다
        deposit(id, 10_000, depositKey, memberId = otherId).andExpect(status().isNotFound)
        withdraw(id, 3_000, withdrawKey, memberId = otherId).andExpect(status().isNotFound)
    }

    private fun requestsWithoutMemberId(id: Long) =
        listOf(
            post("/accounts"),
            get("/accounts/$id"),
            get("/accounts/$id/transactions"),
            post("/accounts/$id/deposit")
                .header(IDEMPOTENCY_KEY_HEADER, newIdempotencyKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content(amount(1_000)),
            post("/accounts/$id/withdraw")
                .header(IDEMPOTENCY_KEY_HEADER, newIdempotencyKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content(amount(1_000)),
        )

    @Test
    fun `X-Member-Id 헤더가 없으면 모든 계좌 API는 400`() {
        requestsWithoutMemberId(createAccount()).forEach {
            mockMvc
                .perform(it)
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value("X-Member-Id 헤더가 필요합니다."))
        }
    }

    @Test
    fun `X-Member-Id 헤더가 숫자가 아니면 모든 계좌 API는 400`() {
        requestsWithoutMemberId(createAccount()).forEach {
            mockMvc
                .perform(it.header(MEMBER_ID_HEADER, "abc"))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value("잘못된 요청 값입니다. (X-Member-Id: abc)"))
        }
    }
}
