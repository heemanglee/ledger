package com.example.ledger.transfer

import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountService
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.deleteAllTransactions
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.newIdempotencyKey
import com.example.ledger.support.ownerIdOf
import com.example.ledger.support.resetSystemAccountBalance
import com.example.ledger.support.saveOwner
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import org.junit.jupiter.api.AfterEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceUtils
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.sql.Connection
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.sql.DataSource
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 멱등성 동시성 테스트가 쓰는 준비 코드와 실행 도구.
 */
abstract class TransferIdempotencyConcurrencyTestSupport {
    @Autowired lateinit var transferService: TransferService

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @Autowired lateinit var transactionRepository: TransactionRepository

    @Autowired lateinit var transactionManager: PlatformTransactionManager

    @Autowired lateinit var dataSource: DataSource

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.deleteAllTransactions()
        // SYSTEM 계좌는 남기고 USER 계좌만 지운다
        accountRepository.deleteAllUserAccounts()
        // 입금으로 바뀐 SYSTEM 잔액을 되돌린다
        jdbcTemplate.resetSystemAccountBalance()
        // 계좌가 회원을 참조하므로(FK) 계좌를 지운 뒤 회원을 지운다
        memberRepository.deleteAllInBatch()
    }

    protected fun createAccount(initialBalance: Long = 0): Long {
        val memberId = memberRepository.saveOwner()
        val id = accountService.create(memberId).id!!
        if (initialBalance > 0) accountService.deposit(memberId, id, initialBalance, newIdempotencyKey())
        return id
    }

    protected fun balanceOf(id: Long) = accountRepository.findById(id).get().balance

    protected fun countOf(
        accountId: Long,
        type: TransactionType,
    ) = transactionRepository.findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(accountId, type).size

    /**
     * 늦게 들어온 요청(T2)의 트랜잭션 안에서, 먼저 들어온 요청(T1)이 커밋을 끝낸 뒤의 동작을 실행한다.
     *
     * 1. 테스트 스레드가 T2 트랜잭션을 열고 1단계 조회를 실행한다. 결과는 null이다.
     * 2. 다른 스레드에서 같은 키로 T1 이체를 실행하고 커밋까지 끝낸다. T2는 아직 락을 잡지 않았으므로 T1은 기다리지 않는다.
     * 3. T2 트랜잭션 안에서 [afterT1Commit]을 실행한다. 이 안에서 TransferService를 호출하면 T2 트랜잭션에 참여한다.
     *
     * [afterT1Commit]에서 호출한 transfer()는 이미 시작된 T2 트랜잭션의 격리 수준을 따르므로, T2를 transfer()와 같은 READ_COMMITTED로 연다.
     * 스레드 실행 시점에 맡기지 않고 순서를 고정하므로 결과가 매번 같다.
     */
    protected fun inT2AfterT1Commits(
        from: Long,
        to: Long,
        amount: Long,
        key: String,
        afterT1Commit: (t1: TransferResult) -> Unit,
    ) {
        val memberId = accountRepository.ownerIdOf(from)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val t2 =
                TransactionTemplate(transactionManager).apply {
                    isolationLevel = TransactionDefinition.ISOLATION_READ_COMMITTED
                }
            t2.executeWithoutResult {
                // T2가 실제로 쓰는 커넥션의 격리 수준을 출력해 설정이 적용됐는지 확인한다
                println("[T2] 격리 수준: ${isolationName(DataSourceUtils.getConnection(dataSource).transactionIsolation)}")

                val beforeT1 = transactionRepository.findByAccountIdAndIdempotencyKey(from, key)
                println("[T2] 1단계 조회 결과: $beforeT1")
                assertNull(beforeT1)

                val t1 =
                    executor
                        .submit<TransferResult> { transferService.transfer(memberId, from, to, amount, key) }
                        .get(10, TimeUnit.SECONDS)
                println("[T1] 커밋 완료: TRANSFER_OUT id=${t1.transferOut.id}, TRANSFER_IN id=${t1.transferIn.id}")

                afterT1Commit(t1)
            }
        } finally {
            executor.shutdown()
        }
    }

    /** 2단계: TransferService와 같은 순서로 계좌 락을 잡는다. */
    protected fun lockAccounts(
        a: Long,
        b: Long,
    ) {
        accountRepository.findByIdForUpdate(minOf(a, b))
        accountRepository.findByIdForUpdate(maxOf(a, b))
    }

    /** 같은 작업을 여러 스레드에서 동시에 시작하고, 성공 결과와 예외를 모아 돌려준다. */
    protected fun runConcurrently(
        threadCount: Int,
        task: () -> TransferResult,
    ): ConcurrentOutcome {
        val executor = Executors.newFixedThreadPool(threadCount)
        val ready = CountDownLatch(threadCount)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threadCount)
        val results = ConcurrentLinkedQueue<TransferResult>()
        val errors = ConcurrentLinkedQueue<Throwable>()

        repeat(threadCount) {
            executor.submit {
                try {
                    ready.countDown()
                    start.await()
                    results.add(task())
                } catch (e: Throwable) {
                    errors.add(e)
                } finally {
                    done.countDown()
                }
            }
        }

        ready.await()
        start.countDown()
        assertTrue(done.await(30, TimeUnit.SECONDS), "작업이 시간 안에 끝나지 않았습니다")
        executor.shutdown()

        val outcome = ConcurrentOutcome(results.toList(), errors.toList())
        println("성공 ${outcome.results.size}건, 실패 ${outcome.errors.size}건, 실패 예외: ${outcome.errorTypes}")
        return outcome
    }

    private fun isolationName(level: Int) =
        when (level) {
            Connection.TRANSACTION_READ_UNCOMMITTED -> "READ_UNCOMMITTED"
            Connection.TRANSACTION_READ_COMMITTED -> "READ_COMMITTED"
            Connection.TRANSACTION_REPEATABLE_READ -> "REPEATABLE_READ"
            Connection.TRANSACTION_SERIALIZABLE -> "SERIALIZABLE"
            else -> "UNKNOWN($level)"
        }

    data class ConcurrentOutcome(
        val results: List<TransferResult>,
        val errors: List<Throwable>,
    ) {
        val errorTypes: Set<String> get() = errors.map { it.javaClass.simpleName }.toSet()
    }
}
