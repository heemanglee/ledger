package com.example.ledger.common

import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountService
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.newIdempotencyKey
import com.example.ledger.support.ownerIdOf
import com.example.ledger.support.saveOwner
import com.example.ledger.transaction.TransactionRepository
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doReturn
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.annotation.Transactional

// 같은 Idempotency-Key 요청이 동시에 들어와 서비스의 키 조회를 함께 통과한 상황을 재현한다.
// 키 조회가 항상 null을 돌려주게 해서, 두 번째 요청의 거래 기록 insert가 DB unique 제약
// (uk_transactions_account_idempotency_key)에 걸리게 만든다. 이때 500이 아니라 409로 응답되는지 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class IdempotencyKeyUniqueConstraintTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var accountRepository: AccountRepository

    @MockitoSpyBean lateinit var transactionRepository: TransactionRepository

    private fun createAccount(): Long = accountService.create(memberRepository.saveOwner()).id!!

    private fun deposit(
        accountId: Long,
        idempotencyKey: String,
    ) = mockMvc.perform(
        post("/accounts/$accountId/deposit")
            .header(MEMBER_ID_HEADER, accountRepository.ownerIdOf(accountId))
            .header(IDEMPOTENCY_KEY_HEADER, idempotencyKey)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"amount": 5000}"""),
    )

    private fun withdraw(
        accountId: Long,
        idempotencyKey: String,
    ) = mockMvc.perform(
        post("/accounts/$accountId/withdraw")
            .header(MEMBER_ID_HEADER, accountRepository.ownerIdOf(accountId))
            .header(IDEMPOTENCY_KEY_HEADER, idempotencyKey)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"amount": 3000}"""),
    )

    private fun transfer(
        from: Long,
        to: Long,
        idempotencyKey: String,
    ) = mockMvc.perform(
        post("/transfers")
            .header(MEMBER_ID_HEADER, accountRepository.ownerIdOf(from))
            .header(IDEMPOTENCY_KEY_HEADER, idempotencyKey)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"fromAccountId": $from, "toAccountId": $to, "amount": 3000}"""),
    )

    private fun skipIdempotencyKeyLookup() {
        doReturn(null).`when`(transactionRepository).findByAccountIdAndIdempotencyKey(anyLong(), anyString())
    }

    @Test
    fun `입금 키 조회를 통과해도 DB unique 제약에 걸리면 409`() {
        val accountId = createAccount()
        val key = newIdempotencyKey()
        skipIdempotencyKeyLookup()

        deposit(accountId, key).andExpect(status().isCreated)
        deposit(accountId, key)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.message", containsString("Idempotency-Key")))
    }

    @Test
    fun `출금 키 조회를 통과해도 DB unique 제약에 걸리면 409`() {
        val accountId = createAccount()
        // 두 번째 출금이 잔액 부족이 아니라 unique 제약에서 거절되도록 두 번 출금할 수 있는 금액을 넣는다
        accountService.deposit(accountRepository.ownerIdOf(accountId), accountId, 10_000, newIdempotencyKey())
        val key = newIdempotencyKey()
        skipIdempotencyKeyLookup()

        withdraw(accountId, key).andExpect(status().isCreated)
        withdraw(accountId, key)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.message", containsString("동시에 처리된 요청")))
    }

    @Test
    fun `이체 키 조회를 통과해도 DB unique 제약에 걸리면 409`() {
        val from = createAccount()
        val to = createAccount()
        accountService.deposit(accountRepository.ownerIdOf(from), from, 10_000, newIdempotencyKey())
        val key = newIdempotencyKey()
        skipIdempotencyKeyLookup()

        transfer(from, to, key).andExpect(status().isCreated)
        transfer(from, to, key)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.message", containsString("Idempotency-Key")))
    }
}
