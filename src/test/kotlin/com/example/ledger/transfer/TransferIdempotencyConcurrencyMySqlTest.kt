package com.example.ledger.transfer

import com.example.ledger.support.MySqlOnly
import com.example.ledger.transaction.TransactionType
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MySQL InnoDB 기본 격리 수준(REPEATABLE_READ)에서 같은 Idempotency-Key 요청이 동시에 들어올 때의 테스트
 *
 * 일반 SELECT는 1단계 조회 시점의 read view를 읽으므로 3단계 재조회가 먼저 처리된 거래 이력을 찾지 못한다.
 * SELECT ... FOR UPDATE는 잠금 읽기라서 락을 기다린 뒤 최신 커밋 버전을 읽고 진행한다.
 * 그래서 늦게 들어온 요청은 TRANSFER_OUT을 저장하는 save()에서 유니크 제약 위반으로 실패한다.
 */
@MySqlOnly
@SpringBootTest
class TransferIdempotencyConcurrencyMySqlTest : TransferIdempotencyConcurrencyTestSupport() {
    @Test
    fun `3단계 재조회에서 먼저 커밋된 거래 이력이 보이지 않는다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val key = UUID.randomUUID().toString()

        inT2AfterT1Commits(a, b, 3_000, key) {
            lockAccounts(a, b)

            // 1단계 조회 시점의 read view를 읽으므로 T1이 커밋한 행이 보이지 않는다
            val transferOut = transactionRepository.findByAccountIdAndIdempotencyKey(a, key)
            println("[T2] 3단계 재조회 결과: $transferOut")
            assertNull(transferOut)
        }
    }

    @Test
    fun `T1 커밋 후 T2가 이체를 실행하면 save에서 유니크 제약 위반이 난다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val key = UUID.randomUUID().toString()

        val e =
            assertFailsWith<DataIntegrityViolationException> {
                inT2AfterT1Commits(a, b, 3_000, key) {
                    transferService.transfer(a, b, 3_000, key)
                }
            }
        println("[T2] 예외: ${e.javaClass.simpleName}, ${e.mostSpecificCause.message}")
        assertTrue(e.mostSpecificCause.message!!.contains("uk_transactions_account_idempotency_key", ignoreCase = true))

        // T2가 롤백되어 이체는 T1의 한 번만 남는다
        assertEquals(7_000, balanceOf(a))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
    }

    @Test
    fun `같은 키로 같은 이체를 동시에 요청하면 락을 기다린 요청이 save에서 유니크 제약 위반으로 실패한다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val key = UUID.randomUUID().toString()

        val outcome = runConcurrently(10) { transferService.transfer(a, b, 3_000, key) }

        // 실패는 모두 유니크 제약 위반이다. FOR UPDATE는 락을 기다린 뒤 최신 버전을 읽고 진행하므로 락 단계에서는 실패하지 않는다.
        assertTrue(
            outcome.errors.all { it is DataIntegrityViolationException },
            "예상하지 못한 예외: ${outcome.errors.map { it.toString() }.distinct()}",
        )

        // 어떤 요청이 실패하든 이체는 한 번만 실행된다
        assertEquals(7_000, balanceOf(a))
        assertEquals(3_000, balanceOf(b))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
        assertEquals(1, countOf(b, TransactionType.TRANSFER_IN))
    }
}
