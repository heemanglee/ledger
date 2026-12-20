package com.example.ledger.account

import com.example.ledger.member.MemberRepository
import com.example.ledger.support.saveOwner
import com.example.ledger.support.systemAccount
import com.fasterxml.jackson.databind.ObjectMapper
import org.hamcrest.Matchers.hasKey
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.nullValue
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

    private val missingId = 999_999L

    // 각 테스트가 독립적으로 계좌를 만든다. 다른 테스트가 만든 id에 기대지 않기 위해서다.
    private fun createAccount(): Long {
        val body =
            mockMvc
                .perform(
                    post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"memberId": ${memberRepository.saveOwner()}}"""),
                ).andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString
        return objectMapper.readTree(body)["id"].asLong()
    }

    private fun amount(value: Long) = """{"amount": $value}"""

    private fun deposit(
        id: Long,
        value: Long,
    ) = mockMvc.perform(post("/accounts/$id/deposit").contentType(MediaType.APPLICATION_JSON).content(amount(value)))

    private fun withdraw(
        id: Long,
        value: Long,
    ) = mockMvc.perform(post("/accounts/$id/withdraw").contentType(MediaType.APPLICATION_JSON).content(amount(value)))

    // ---- 계좌 생성 ----

    private fun createAccountRequest(body: String) =
        mockMvc.perform(post("/accounts").contentType(MediaType.APPLICATION_JSON).content(body))

    @Test
    fun `계좌를 생성하면 상태 코드 201과 소유 회원 id, 잔액 0을 돌려준다`() {
        val memberId = memberRepository.saveOwner()
        createAccountRequest("""{"memberId": $memberId}""")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").isNumber)
            .andExpect(jsonPath("$.type").value("USER"))
            .andExpect(jsonPath("$.memberId").value(memberId))
            .andExpect(jsonPath("$.balance").value(0))
    }

    @Test
    fun `요청 본문에 type을 SYSTEM으로 넣어도 USER 계좌가 만들어진다`() {
        // CreateAccountRequest에는 type이 없으므로 Jackson이 모르는 필드로 보고 무시한다
        val memberId = memberRepository.saveOwner()
        createAccountRequest("""{"memberId": $memberId, "type": "SYSTEM"}""")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.type").value("USER"))
            .andExpect(jsonPath("$.memberId").value(memberId))
    }

    @Test
    fun `memberId 없이 계좌를 생성하면 400`() {
        createAccountRequest("{}")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("회원 id는 필수입니다."))
    }

    @Test
    fun `없는 회원으로 계좌를 생성하면 404`() {
        createAccountRequest("""{"memberId": $missingId}""")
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
    fun `0 이하 금액 입금은 400`() {
        val id = createAccount()
        deposit(id, 0)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.message").value("금액은 0보다 커야 합니다."))
    }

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
    fun `잔액보다 많이 출금하면 409이고 잔액과 거래 기록은 변하지 않는다`() {
        val id = createAccount()
        deposit(id, 1_000)
        withdraw(id, 5_000)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.status").value(409))

        // 실패한 출금이 부분적으로라도 반영되지 않았는지 확인한다
        mockMvc.perform(get("/accounts/$id")).andExpect(jsonPath("$.balance").value(1_000))
        mockMvc.perform(get("/accounts/$id/transactions")).andExpect(jsonPath("$", hasSize<Any>(1)))
    }

    @Test
    fun `0 이하 금액 출금은 400`() {
        val id = createAccount()
        withdraw(id, -100).andExpect(status().isBadRequest)
    }

    @Test
    fun `없는 계좌에서 출금하면 404`() {
        withdraw(missingId, 1_000).andExpect(status().isNotFound)
    }

    // ---- 잔액 조회 ----

    @Test
    fun `잔액 조회 성공`() {
        val id = createAccount()
        deposit(id, 5_000)
        mockMvc
            .perform(get("/accounts/$id"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(id))
            .andExpect(jsonPath("$.memberId").isNumber)
            .andExpect(jsonPath("$.balance").value(5_000))
    }

    @Test
    fun `SYSTEM 계좌를 조회하면 type은 SYSTEM, memberId는 null이다`() {
        val systemId = accountRepository.systemAccount().id!!
        mockMvc
            .perform(get("/accounts/$systemId"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(systemId))
            .andExpect(jsonPath("$.type").value("SYSTEM"))
            // 키가 빠진 응답과 구분하려고 memberId 키가 있고 값이 null인지 함께 확인한다
            .andExpect(jsonPath("$", hasKey("memberId")))
            .andExpect(jsonPath("$.memberId").value(nullValue()))
            .andExpect(jsonPath("$.balance").value(0))
    }

    @Test
    fun `없는 계좌 조회는 404`() {
        mockMvc
            .perform(get("/accounts/$missingId"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("계좌를 찾을 수 없습니다. (id: $missingId)"))
    }

    // ---- 거래 기록 조회 ----

    @Test
    fun `거래 기록은 최신순으로 조회된다`() {
        val id = createAccount()
        deposit(id, 10_000)
        withdraw(id, 3_000)
        mockMvc
            .perform(get("/accounts/$id/transactions"))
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
        mockMvc
            .perform(get("/accounts/$id/transactions").param("type", "DEPOSIT"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(2)))
            .andExpect(
                jsonPath("$[*].type").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.`is`("DEPOSIT"))),
            )
    }

    @Test
    fun `잘못된 type 값은 400`() {
        val id = createAccount()
        mockMvc
            .perform(get("/accounts/$id/transactions").param("type", "TRANSFER"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("잘못된 요청 값입니다. (type: TRANSFER)"))
    }

    @Test
    fun `SYSTEM 계좌의 거래 기록도 조회할 수 있다`() {
        val systemId = accountRepository.systemAccount().id!!
        // 입금과 출금의 SYSTEM 상대 기록(쌍 기록)은 아직 없으므로 빈 배열이다
        mockMvc
            .perform(get("/accounts/$systemId/transactions"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(0)))
    }

    // ---- SYSTEM 계좌 입금과 출금 거절 ----

    @Test
    fun `SYSTEM 계좌에 입금하면 400이고 잔액과 거래 기록은 그대로다`() {
        val systemId = accountRepository.systemAccount().id!!
        deposit(systemId, 1_000)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("시스템 계좌는 입금, 출금, 이체 대상으로 쓸 수 없습니다. (id: $systemId)"))

        mockMvc.perform(get("/accounts/$systemId")).andExpect(jsonPath("$.balance").value(0))
        mockMvc.perform(get("/accounts/$systemId/transactions")).andExpect(jsonPath("$", hasSize<Any>(0)))
    }

    @Test
    fun `SYSTEM 계좌에서 출금하면 400이고 잔액과 거래 기록은 그대로다`() {
        val systemId = accountRepository.systemAccount().id!!
        withdraw(systemId, 1_000)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("시스템 계좌는 입금, 출금, 이체 대상으로 쓸 수 없습니다. (id: $systemId)"))

        // SYSTEM 계좌는 도메인 출금에서 음수 잔액을 허용하지만, API에서 거절되므로 잔액은 0 그대로다
        mockMvc.perform(get("/accounts/$systemId")).andExpect(jsonPath("$.balance").value(0))
        mockMvc.perform(get("/accounts/$systemId/transactions")).andExpect(jsonPath("$", hasSize<Any>(0)))
    }

    @Test
    fun `없는 계좌의 거래 기록 조회는 404`() {
        mockMvc.perform(get("/accounts/$missingId/transactions")).andExpect(status().isNotFound)
    }
}
