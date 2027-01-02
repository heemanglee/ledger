package com.example.ledger.transfer

import com.example.ledger.support.ownerIdOf
import com.example.ledger.transaction.TransactionType
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID
import kotlin.test.assertEquals

/**
 * 같은 Idempotency-Key의 이체 요청이 동시에 들어올 때의 테스트
 *
 * transfer()는 READ_COMMITTED라서 SELECT마다 read view를 새로 만든다.
 * 늦게 들어온 요청은 계좌 락을 얻은 뒤 3단계 재조회에서 먼저 커밋된 거래 이력을 찾아 처음 결과를 돌려준다.
 */
@SpringBootTest
class TransferIdempotencyConcurrencyMySqlTest : TransferIdempotencyConcurrencyTestSupport() {
    @Test
    fun `3단계 재조회에서 먼저 커밋된 거래 이력이 보인다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val key = UUID.randomUUID().toString()

        inT2AfterT1Commits(a, b, 3_000, key) { t1 ->
            lockAccounts(a, b)

            // 1단계 조회 결과는 null이었지만, 재조회는 read view를 새로 만들어 T1이 커밋한 행을 읽는다
            val transferOut = transactionRepository.findByAccountIdAndIdempotencyKey(a, key)
            println("[T2] 3단계 재조회 결과: $transferOut")
            assertEquals(t1.transferOut.id, transferOut?.id)
        }
    }

    @Test
    fun `T1 커밋 후 T2가 같은 키로 이체를 실행하면 T1의 결과를 돌려받는다`() {
        val a = createAccount(10_000)
        val b = createAccount()
        val key = UUID.randomUUID().toString()

        inT2AfterT1Commits(a, b, 3_000, key) { t1 ->
            val t2 = transferService.transfer(accountRepository.ownerIdOf(a), a, b, 3_000, key)
            assertEquals(t1.transferOut.id, t2.transferOut.id)
            assertEquals(t1.transferIn.id, t2.transferIn.id)
        }

        assertTransferredOnce(a, b)
    }

    // 위의 두 테스트는 격리 수준을 테스트 트랜잭션에서 지정한다.
    // 이 테스트는 transfer()가 트랜잭션을 직접 시작하므로 transfer()에 지정한 격리 수준을 검증한다.
    @Test
    fun `같은 키로 전액 이체 10건을 동시에 요청하면 한 번만 반영되고 모두 같은 기록을 돌려받는다`() {
        val a = createAccount(3_000)
        val b = createAccount()
        val memberId = accountRepository.ownerIdOf(a)
        val key = UUID.randomUUID().toString()

        // 첫 이체 뒤 잔액이 0이므로, 재조회가 먼저 커밋된 이체를 읽지 못하면 뒤 요청은 잔액 부족으로 실패한다
        val outcome = runConcurrently(10) { transferService.transfer(memberId, a, b, 3_000, key) }

        assertEquals(emptyList(), outcome.errors)
        assertEquals(10, outcome.results.size)
        assertEquals(
            1,
            outcome.results
                .map { it.transferOut.id to it.transferIn.id }
                .toSet()
                .size,
        )
        assertTransferredOnce(a, b, expectedFromBalance = 0)
    }

    private fun assertTransferredOnce(
        from: Long,
        to: Long,
        expectedFromBalance: Long = 7_000,
    ) {
        assertEquals(expectedFromBalance, balanceOf(from))
        assertEquals(3_000, balanceOf(to))
        assertEquals(1, countOf(from, TransactionType.TRANSFER_OUT))
        assertEquals(1, countOf(to, TransactionType.TRANSFER_IN))
    }
}
