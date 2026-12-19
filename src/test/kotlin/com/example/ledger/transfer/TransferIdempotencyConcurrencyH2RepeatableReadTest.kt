package com.example.ledger.transfer

import com.example.ledger.support.H2Only
import com.example.ledger.transaction.TransactionType
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.CannotAcquireLockException
import org.springframework.dao.DataIntegrityViolationException
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * H2를 REPEATABLE_READ로 바꿨을 때 같은 Idempotency-Key 요청이 동시에 들어올 때의 동작.
 *
 * 일반 SELECT가 1단계 조회 시점의 스냅샷을 읽는 것은 MySQL InnoDB와 같다.
 * 다른 점은 락을 기다린 뒤의 SELECT ... FOR UPDATE다. 기다리는 동안 그 행이 다른 트랜잭션의 커밋으로 바뀌면
 * H2는 SQLSTATE 40001(Deadlock detected)로 트랜잭션을 롤백한다. MySQL은 최신 커밋 버전을 읽고 진행한다.
 */
@H2Only
@SpringBootTest(properties = ["spring.datasource.hikari.transaction-isolation=TRANSACTION_REPEATABLE_READ"])
class TransferIdempotencyConcurrencyH2RepeatableReadTest : TransferIdempotencyConcurrencyTestSupport() {
    @Test
    fun `3단계 재조회에서 먼저 커밋된 거래 이력이 보이지 않는다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val idempotencyKey = UUID.randomUUID().toString()

        inT2AfterT1Commits(a, b, 3_000, idempotencyKey) {
            lockAccounts(a, b)

            // 1단계 조회 시점의 스냅샷을 읽으므로 T1이 커밋한 행이 보이지 않는다
            val transferOut = transactionRepository.findByAccountIdAndIdempotencyKey(a, idempotencyKey)
            println("[T2] 3단계 재조회 결과: $transferOut")
            assertNull(transferOut)
        }
    }

    @Test
    fun `T1 커밋 후 T2가 이체를 실행하면 save에서 유니크 제약 위반이 난다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val idempotencyKey = UUID.randomUUID().toString()

        // T2는 T1이 커밋한 뒤에 락을 요청하므로 락을 기다리지 않는다. 그래서 FOR UPDATE는 에러 없이 끝나고,
        // 3단계 재조회가 스냅샷을 읽어 null을 받은 뒤 TRANSFER_OUT을 저장하다가 유니크 제약에 걸린다.
        val e =
            assertFailsWith<DataIntegrityViolationException> {
                inT2AfterT1Commits(a, b, 3_000, idempotencyKey) {
                    transferService.transfer(a, b, 3_000, idempotencyKey)
                }
            }
        println("[T2] 예외: ${e.javaClass.simpleName}, ${e.mostSpecificCause.message}")
        assertTrue(e.mostSpecificCause.message!!.contains("uk_transactions_account_idempotency_key", ignoreCase = true))

        // T2가 롤백되어 이체는 T1의 한 번만 남는다
        assertEquals(7_000, balanceOf(a))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
    }

    @Test
    fun `같은 키로 같은 이체를 동시에 요청하면 일부 요청이 락 단계나 save에서 실패하고 이체는 한 번만 실행된다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val idempotencyKey = UUID.randomUUID().toString()

        val outcome = runConcurrently(10) { transferService.transfer(a, b, 3_000, idempotencyKey) }

        // 요청마다 1단계 조회와 락 요청이 먼저 처리된 요청의 커밋보다 앞인지 뒤인지에 따라 결과가 갈린다.
        // - 1단계 조회가 커밋 뒤: 먼저 처리된 기록을 찾아 성공한다.
        // - 락을 기다리는 동안 커밋됨: FOR UPDATE에서 40001이 나서 CannotAcquireLockException으로 실패한다(H2만의 동작).
        // - 1단계 조회는 커밋 전, 락 요청은 커밋 뒤: 락을 기다리지 않으므로 FOR UPDATE는 통과하고,
        //   3단계 재조회가 스냅샷을 읽어 null을 받은 뒤 save()에서 DataIntegrityViolationException으로 실패한다.
        // 어느 경로가 몇 건 나올지는 실행 시점에 따라 달라지므로 건수는 단정하지 않고 출력으로 확인한다.
        assertTrue(
            outcome.errors.all { it is CannotAcquireLockException || it is DataIntegrityViolationException },
            "예상하지 못한 예외: ${outcome.errors.map { it.toString() }.distinct()}",
        )

        // 어떤 요청이 실패하든 이체는 한 번만 실행된다
        assertEquals(7_000, balanceOf(a))
        assertEquals(3_000, balanceOf(b))
        assertEquals(1, countOf(a, TransactionType.TRANSFER_OUT))
        assertEquals(1, countOf(b, TransactionType.TRANSFER_IN))
    }
}
