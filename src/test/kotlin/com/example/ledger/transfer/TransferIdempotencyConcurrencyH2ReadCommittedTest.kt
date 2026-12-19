package com.example.ledger.transfer

import com.example.ledger.support.H2Only
import com.example.ledger.transaction.TransactionType
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * H2 기본 격리 수준(READ_COMMITTED)에서 같은 Idempotency-Key 요청이 동시에 들어올 때의 동작.
 * READ_COMMITTED는 조회할 때마다 최신 커밋 결과를 읽으므로 3단계 재조회가 먼저 처리된 거래 이력을 찾는다.
 */
@H2Only
@SpringBootTest
class TransferIdempotencyConcurrencyH2ReadCommittedTest : TransferIdempotencyConcurrencyTestSupport() {
    @Test
    fun `3단계 재조회에서 먼저 커밋된 거래 이력이 보인다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val idempotencyKey = UUID.randomUUID().toString()

        inT2AfterT1Commits(a, b, 3_000, idempotencyKey) { t1 ->
            lockAccounts(a, b)

            val transferOut = transactionRepository.findByAccountIdAndIdempotencyKey(a, idempotencyKey)
            println("[T2] 3단계 재조회 결과: id=${transferOut?.id}")
            assertNotNull(transferOut, "3단계 재조회에서 T1이 저장한 TRANSFER_OUT이 보이지 않습니다")
            assertEquals(t1.transferOut.id, transferOut.id)

            // 멱등 응답을 만들려면 짝이 되는 TRANSFER_IN도 보여야 한다
            val transferIn = transactionRepository.findByTransferOutId(transferOut.id!!)
            assertNotNull(transferIn, "3단계 재조회에서 T1이 저장한 TRANSFER_IN이 보이지 않습니다")
            assertEquals(t1.transferIn.id, transferIn.id)
        }

        assertEquals(7_000, balanceOf(a))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
    }

    @Test
    fun `T1 커밋 후 T2가 이체를 실행하면 T1의 결과를 그대로 돌려받는다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val idempotencyKey = UUID.randomUUID().toString()

        inT2AfterT1Commits(a, b, 3_000, idempotencyKey) { t1 ->
            // T2 트랜잭션에 참여한다. 3단계 재조회에서 T1의 기록을 찾아 이체 없이 돌려준다.
            val t2 = transferService.transfer(a, b, 3_000, idempotencyKey)
            println("[T2] 이체 결과: TRANSFER_OUT id=${t2.transferOut.id}")
            assertEquals(t1.transferOut.id, t2.transferOut.id)
            assertEquals(t1.transferIn.id, t2.transferIn.id)
        }

        assertEquals(7_000, balanceOf(a))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
    }

    @Test
    fun `같은 키로 같은 이체를 동시에 요청하면 모두 같은 결과를 받고 이체는 한 번만 실행된다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val idempotencyKey = UUID.randomUUID().toString()

        val outcome = runConcurrently(10) { transferService.transfer(a, b, 3_000, idempotencyKey) }

        assertTrue(outcome.errors.isEmpty(), "예외가 발생했습니다: ${outcome.errors.map { it.toString() }.distinct()}")
        assertEquals(
            1,
            outcome.results
                .map { it.transferOut.id }
                .distinct()
                .size,
        )
        assertEquals(
            1,
            outcome.results
                .map { it.transferIn.id }
                .distinct()
                .size,
        )
        assertEquals(7_000, balanceOf(a))
        assertEquals(3_000, balanceOf(b))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
        assertEquals(1, countOf(b, TransactionType.TRANSFER_IN))
    }
}
