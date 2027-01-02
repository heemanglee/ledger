package com.example.ledger.transfer

import com.example.ledger.account.AccountRepository
import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
import com.example.ledger.common.MEMBER_ID_HEADER
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.ownerIdOf
import com.example.ledger.support.saveOwner
import com.fasterxml.jackson.databind.ObjectMapper
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TransferControllerTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var objectMapper: ObjectMapper

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var accountRepository: AccountRepository

    private val missingId = 999_999L

    private fun createAccount(
        initialBalance: Long = 0,
        memberId: Long = memberRepository.saveOwner(),
    ): Long {
        val body =
            mockMvc
                .perform(post("/accounts").header(MEMBER_ID_HEADER, memberId))
                .andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString
        val id = objectMapper.readTree(body)["id"].asLong()
        if (initialBalance > 0) {
            mockMvc
                .perform(
                    post(
                        "/accounts/$id/deposit",
                    ).contentType(MediaType.APPLICATION_JSON)
                        .header(MEMBER_ID_HEADER, memberId)
                        .header(IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                        .content("""{"amount": $initialBalance}"""),
                ).andExpect(status().isCreated)
        }
        return id
    }

    private fun transfer(
        from: Long,
        to: Long,
        amount: Long,
        memberId: Long = accountRepository.ownerIdOf(from),
    ) = mockMvc.perform(transferRequest(from, to, amount).header(MEMBER_ID_HEADER, memberId))

    private fun transferRequest(
        from: Long,
        to: Long,
        amount: Long,
    ) = post("/transfers")
        .header(IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
        .contentType(MediaType.APPLICATION_JSON)
        .content("""{"fromAccountId": $from, "toAccountId": $to, "amount": $amount}""")

    private fun balanceOf(id: Long) = get("/accounts/$id").header(MEMBER_ID_HEADER, accountRepository.ownerIdOf(id))

    private fun transactionsOf(id: Long) =
        get("/accounts/$id/transactions").header(MEMBER_ID_HEADER, accountRepository.ownerIdOf(id))

    @Test
    fun `이체 성공 시 양쪽 잔액이 바뀌고 TRANSFER_OUT과 TRANSFER_IN이 기록된다`() {
        val a = createAccount(10_000)
        val b = createAccount(2_000)

        transfer(a, b, 3_000)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.transferOut.accountId").value(a))
            .andExpect(jsonPath("$.transferOut.type").value("TRANSFER_OUT"))
            .andExpect(jsonPath("$.transferOut.amount").value(3_000))
            .andExpect(jsonPath("$.transferOut.balanceAfter").value(7_000))
            .andExpect(jsonPath("$.transferIn.accountId").value(b))
            .andExpect(jsonPath("$.transferIn.type").value("TRANSFER_IN"))
            .andExpect(jsonPath("$.transferIn.balanceAfter").value(5_000))

        mockMvc.perform(balanceOf(a)).andExpect(jsonPath("$.balance").value(7_000))
        mockMvc.perform(balanceOf(b)).andExpect(jsonPath("$.balance").value(5_000))
        mockMvc
            .perform(transactionsOf(a).param("type", "TRANSFER_OUT"))
            .andExpect(jsonPath("$", hasSize<Any>(1)))
        mockMvc
            .perform(transactionsOf(b).param("type", "TRANSFER_IN"))
            .andExpect(jsonPath("$", hasSize<Any>(1)))
    }

    @Test
    fun `id가 큰 계좌에서 작은 계좌로 이체해도 성공한다`() {
        // 락은 작은 id부터 잡지만 출금과 입금 방향은 요청대로 적용되는지 확인한다
        val small = createAccount()
        val large = createAccount(5_000)

        transfer(large, small, 5_000).andExpect(status().isCreated)

        mockMvc.perform(balanceOf(large)).andExpect(jsonPath("$.balance").value(0))
        mockMvc.perform(balanceOf(small)).andExpect(jsonPath("$.balance").value(5_000))
    }

    @Test
    fun `같은 계좌로 이체하면 400`() {
        val a = createAccount(10_000)
        transfer(a, a, 1_000)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("같은 계좌로는 이체할 수 없습니다."))
        mockMvc.perform(transactionsOf(a)).andExpect(jsonPath("$", hasSize<Any>(1)))
    }

    @Test
    fun `잔액보다 많이 이체하면 409이고 양쪽 잔액은 그대로다`() {
        val a = createAccount(1_000)
        val b = createAccount()

        transfer(a, b, 5_000).andExpect(status().isConflict)

        mockMvc.perform(balanceOf(a)).andExpect(jsonPath("$.balance").value(1_000))
        mockMvc.perform(balanceOf(b)).andExpect(jsonPath("$.balance").value(0))
    }

    @Test
    fun `1원과 1억원은 이체할 수 있다`() {
        val a = createAccount(100_000_001)
        val b = createAccount()

        transfer(a, b, 1).andExpect(status().isCreated)
        transfer(a, b, 100_000_000).andExpect(status().isCreated)

        mockMvc.perform(balanceOf(a)).andExpect(jsonPath("$.balance").value(0))
        mockMvc.perform(balanceOf(b)).andExpect(jsonPath("$.balance").value(100_000_001))
    }

    @Test
    fun `1원 미만이거나 1억원을 넘는 이체는 400이고 양쪽 잔액은 그대로다`() {
        val a = createAccount(200_000_000)
        val b = createAccount()

        listOf(-100L, 0L, 100_000_001L).forEach { value ->
            transfer(a, b, value)
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("금액은 1원 이상 1억원 이하여야 합니다. (요청: $value)"))
        }

        mockMvc.perform(balanceOf(a)).andExpect(jsonPath("$.balance").value(200_000_000))
        mockMvc.perform(balanceOf(b)).andExpect(jsonPath("$.balance").value(0))
    }

    @Test
    fun `보내는 계좌나 받는 계좌가 없으면 404`() {
        val a = createAccount(1_000)
        transfer(missingId, a, 1_000).andExpect(status().isNotFound)
        transfer(a, missingId, 1_000).andExpect(status().isNotFound)
        mockMvc.perform(balanceOf(a)).andExpect(jsonPath("$.balance").value(1_000))
    }

    // ---- 소유주 검증 ----

    @Test
    fun `다른 회원의 계좌에서 이체하면 없는 계좌와 같은 404이고 양쪽 잔액은 그대로다`() {
        val a = createAccount(10_000)
        val b = createAccount()

        // 입금 계좌의 소유주가 남의 계좌에서 자기 계좌로 이체를 시도한다
        transfer(a, b, 3_000, memberId = accountRepository.ownerIdOf(b))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $a)"))

        mockMvc.perform(balanceOf(a)).andExpect(jsonPath("$.balance").value(10_000))
        mockMvc.perform(balanceOf(b)).andExpect(jsonPath("$.balance").value(0))
    }

    @Test
    fun `본인의 다른 계좌로 이체하면 400이고 양쪽 잔액은 그대로다`() {
        val memberId = memberRepository.saveOwner()
        val a = createAccount(10_000, memberId)
        val b = createAccount(memberId = memberId)

        transfer(a, b, 3_000)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("본인 계좌로는 이체할 수 없습니다. (id: $b)"))

        mockMvc.perform(balanceOf(a)).andExpect(jsonPath("$.balance").value(10_000))
        mockMvc.perform(balanceOf(b)).andExpect(jsonPath("$.balance").value(0))
    }

    @Test
    fun `X-Member-Id 헤더가 없거나 숫자가 아니면 이체는 400`() {
        val a = createAccount(10_000)
        val b = createAccount()

        mockMvc
            .perform(transferRequest(a, b, 3_000))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("X-Member-Id 헤더가 필요합니다."))
        mockMvc
            .perform(transferRequest(a, b, 3_000).header(MEMBER_ID_HEADER, "abc"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("잘못된 요청 값입니다. (X-Member-Id: abc)"))

        mockMvc.perform(balanceOf(a)).andExpect(jsonPath("$.balance").value(10_000))
    }
}
