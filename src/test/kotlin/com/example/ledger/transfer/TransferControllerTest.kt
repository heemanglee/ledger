package com.example.ledger.transfer

import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
import com.example.ledger.member.MemberRepository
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

    private val missingId = 999_999L

    private fun createAccount(initialBalance: Long = 0): Long {
        val body =
            mockMvc
                .perform(
                    post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"memberId": ${memberRepository.saveOwner()}}"""),
                ).andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString
        val id = objectMapper.readTree(body)["id"].asLong()
        if (initialBalance > 0) {
            mockMvc
                .perform(
                    post(
                        "/accounts/$id/deposit",
                    ).contentType(MediaType.APPLICATION_JSON)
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
    ) = mockMvc.perform(
        post("/transfers")
            .header(IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"fromAccountId": $from, "toAccountId": $to, "amount": $amount}"""),
    )

    private fun balanceOf(id: Long) = get("/accounts/$id")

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
            .perform(get("/accounts/$a/transactions").param("type", "TRANSFER_OUT"))
            .andExpect(jsonPath("$", hasSize<Any>(1)))
        mockMvc
            .perform(get("/accounts/$b/transactions").param("type", "TRANSFER_IN"))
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
        mockMvc.perform(get("/accounts/$a/transactions")).andExpect(jsonPath("$", hasSize<Any>(1)))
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
}
