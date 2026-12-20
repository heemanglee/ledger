package com.example.ledger.account

import com.example.ledger.common.InsufficientBalanceException
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.saveOwner
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// @Transactional을 붙이지 않는다.
// 붙이면 계좌 생성이 테스트 트랜잭션 안에서 커밋되지 않아 다른 스레드에서 계좌가 보이지 않고,
// 각 스레드의 출금이 실제로 커밋되면서 락을 두고 경합하는 상황을 재현할 수 없다.
// 대신 @AfterEach에서 직접 지워 다음 테스트와 데이터가 섞이지 않게 한다.
@SpringBootTest
class AccountConcurrencyTest {
    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var transactionRepository: TransactionRepository

    @AfterEach
    fun cleanUp() {
        // 거래 기록이 계좌를 참조하므로 거래 → 계좌 순서로 지운다
        transactionRepository.deleteAllInBatch()
        // SYSTEM 계좌는 남기고 USER 계좌만 지운다
        accountRepository.deleteAllUserAccounts()
        // 계좌가 회원을 참조하므로(FK) 계좌를 지운 뒤 회원을 지운다
        memberRepository.deleteAllInBatch()
    }

    @Test
    fun `잔액 10,000원 계좌에 1,000원 출금 20건을 동시에 요청하면 10건만 성공한다`() {
        val accountId = accountService.create(memberRepository.saveOwner()).id!!
        accountService.deposit(accountId, 10_000)

        val threadCount = 20
        val executor = Executors.newFixedThreadPool(threadCount)
        val ready = CountDownLatch(threadCount)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threadCount)

        // 여러 스레드가 동시에 올리므로 일반 Int가 아니라 AtomicInteger를 쓴다
        val success = AtomicInteger()
        val insufficient = AtomicInteger()
        val unexpected = AtomicInteger()

        repeat(threadCount) {
            executor.submit {
                try {
                    ready.countDown()
                    // ready의 count를 1씩 줄인다
                    // count가 0이되면 메인 스레드가 실행한 ready.await()에서 값이 반환되고, start의 countDown()에 의해,
                    // start.await()도 값이 반환되어 작업자 스레드가 withdraw()를 호출할 수 있다.
                    start.await()
                    // 대기 중이던 20개의 스레드가 동시에 withdraw()를 호출한다
                    accountService.withdraw(accountId, 1_000)
                    success.incrementAndGet()
                } catch (e: InsufficientBalanceException) {
                    insufficient.incrementAndGet()
                } catch (e: Exception) {
                    unexpected.incrementAndGet()
                } finally {
                    // 예외가 발생하더라도 반드시 done의 count를 1씩 줄여, 메인 스레드에서 무한 대기하지 않도록 한다
                    done.countDown()
                }
            }
        }

        ready.await()
        start.countDown()
        // 무한 대기 방지: 데드락 등으로 안 끝나면 테스트가 걸려 있지 않고 실패하게 한다
        // done의 count가 0이 되면 done.await는 true를 반환한다
        assertTrue(done.await(30, TimeUnit.SECONDS), "출금 작업이 시간 안에 끝나지 않았습니다")
        executor.shutdown()

        assertEquals(0, unexpected.get(), "잔액 부족 외의 예외가 발생했습니다")
        assertEquals(10, success.get())
        assertEquals(10, insufficient.get())
        assertEquals(0, accountRepository.findById(accountId).get().balance)
        assertEquals(
            10,
            transactionRepository
                .findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(
                    accountId,
                    TransactionType.WITHDRAW,
                ).size,
        )
    }
}
