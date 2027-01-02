package com.example.ledger.account

import com.example.ledger.common.InsufficientBalanceException
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.deleteAllTransactions
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.newIdempotencyKey
import com.example.ledger.support.ownerIdOf
import com.example.ledger.support.resetSystemAccountBalance
import com.example.ledger.support.saveOwner
import com.example.ledger.support.systemAccount
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import com.example.ledger.transfer.TransferService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import java.util.concurrent.ConcurrentLinkedQueue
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

    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @AfterEach
    fun cleanUp() {
        // 거래 기록이 계좌를 참조하므로 거래 → 계좌 순서로 지운다
        jdbcTemplate.deleteAllTransactions()
        // SYSTEM 계좌는 남기고 USER 계좌만 지운다
        accountRepository.deleteAllUserAccounts()
        // 입금과 출금으로 바뀐 SYSTEM 잔액을 되돌린다
        jdbcTemplate.resetSystemAccountBalance()
        // 계좌가 회원을 참조하므로(FK) 계좌를 지운 뒤 회원을 지운다
        memberRepository.deleteAllInBatch()
    }

    @Test
    fun `잔액 10,000원 계좌에 1,000원 출금 20건을 동시에 요청하면 10건만 성공한다`() {
        val memberId = memberRepository.saveOwner()
        val accountId = accountService.create(memberId).id!!
        accountService.deposit(memberId, accountId, 10_000, newIdempotencyKey())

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
                    accountService.withdraw(memberId, accountId, 1_000, newIdempotencyKey())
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
        // 성공한 출금 10건만 SYSTEM DEPOSIT으로 기록되고, 초기 입금으로 내려간 SYSTEM 잔액이 0으로 돌아온다
        val system = accountRepository.systemAccount()
        assertEquals(0, system.balance)
        assertEquals(
            10,
            transactionRepository
                .findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(
                    system.id!!,
                    TransactionType.DEPOSIT,
                ).size,
        )
    }

    @Autowired lateinit var transferService: TransferService

    // 작업을 동시에 시작시키고, 끝까지 기다린 뒤 작업별 예외를 돌려준다(성공한 작업은 null).
    private fun runConcurrently(tasks: List<() -> Any?>): List<Throwable?> {
        val executor = Executors.newFixedThreadPool(tasks.size)
        val ready = CountDownLatch(tasks.size)
        val start = CountDownLatch(1)
        val futures =
            tasks.map { task ->
                executor.submit<Throwable?> {
                    ready.countDown()
                    start.await()
                    runCatching(task).exceptionOrNull()
                }
            }
        ready.await()
        start.countDown()
        // 데드락 등으로 끝나지 않으면 테스트가 걸려 있지 않고 실패하게 한다
        val errors = futures.map { it.get(30, TimeUnit.SECONDS) }
        executor.shutdown()
        return errors
    }

    @Test
    fun `여러 계좌의 입금과 그 계좌 사이의 이체를 동시에 실행해도 데드락 없이 끝나고 원장 합계가 0이다`() {
        val a = accountService.create(memberRepository.saveOwner()).id!!
        val b = accountService.create(memberRepository.saveOwner()).id!!
        val c = accountService.create(memberRepository.saveOwner()).id!!
        val owners = listOf(a, b, c).associateWith { accountRepository.ownerIdOf(it) }
        val systemId = accountRepository.systemAccount().id!!

        // 입금은 USER → SYSTEM, 이체는 id가 작은 USER → 큰 USER 순서로 잠근다.
        // SYSTEM을 잡은 트랜잭션은 다른 락을 기다리지 않으므로, 이체가 잡은 USER 락과 엮여도 순환 대기가 생기지 않는다.
        val deposits =
            listOf(a, b, c).flatMap { id ->
                List(10) { { accountService.deposit(owners.getValue(id), id, 1_000, newIdempotencyKey()) } }
            }
        val transfers =
            List(10) { i ->
                val (from, to) = if (i % 2 == 0) a to b else b to a
                { transferService.transfer(owners.getValue(from), from, to, 100, newIdempotencyKey()) }
            }
        val errors = runConcurrently(deposits + transfers)

        // 이체는 입금보다 먼저 실행되면 잔액 부족으로 실패할 수 있다. 그 외의 예외(데드락 등)는 없어야 한다.
        val unexpected = errors.filterNotNull().filter { it !is InsufficientBalanceException }
        assertEquals(emptyList(), unexpected)
        assertEquals(0, errors.take(deposits.size).count { it != null }, "입금은 모두 성공해야 합니다")

        val balances = listOf(a, b, c).sumOf { accountRepository.findById(it).get().balance }
        assertEquals(30_000, balances)
        assertEquals(-30_000, accountRepository.findById(systemId).get().balance)
        assertEquals(
            30,
            transactionRepository
                .findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(
                    systemId,
                    TransactionType.WITHDRAW,
                ).size,
        )
    }

    @Test
    fun `같은 계좌에 같은 키로 입금 10건을 동시에 요청하면 한 번만 반영되고 모두 같은 기록을 돌려받는다`() {
        val memberId = memberRepository.saveOwner()
        val accountId = accountService.create(memberId).id!!
        val systemId = accountRepository.systemAccount().id!!
        val key = newIdempotencyKey()
        val results = ConcurrentLinkedQueue<Long>()

        // 같은 키의 요청은 USER 락에서 차례로 처리된다. deposit()은 READ_COMMITTED라서 락 획득 후 재조회가
        // 먼저 커밋된 입금을 읽으므로, 뒤 요청은 유니크 제약까지 가지 않고 첫 요청의 기록을 그대로 돌려받는다.
        val errors =
            runConcurrently(List(10) { { results += accountService.deposit(memberId, accountId, 5_000, key).id!! } })

        assertEquals(emptyList(), errors.filterNotNull())
        assertEquals(10, results.size)
        assertEquals(1, results.toSet().size)
        assertEquals(5_000, accountRepository.findById(accountId).get().balance)
        assertEquals(-5_000, accountRepository.findById(systemId).get().balance)
        assertEquals(1, transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(accountId).size)
        assertEquals(1, transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(systemId).size)
    }

    @Test
    fun `같은 키로 전액 출금 10건을 동시에 요청하면 한 번만 반영되고 모두 같은 기록을 돌려받는다`() {
        val memberId = memberRepository.saveOwner()
        val accountId = accountService.create(memberId).id!!
        val systemId = accountRepository.systemAccount().id!!
        accountService.deposit(memberId, accountId, 5_000, newIdempotencyKey())
        val key = newIdempotencyKey()
        val results = ConcurrentLinkedQueue<Long>()

        // 첫 출금 뒤 잔액이 0이므로, 락 획득 후 재조회가 잔액 검사보다 늦으면 뒤 요청은 잔액 부족으로 실패한다.
        val errors =
            runConcurrently(List(10) { { results += accountService.withdraw(memberId, accountId, 5_000, key).id!! } })

        assertEquals(emptyList(), errors.filterNotNull())
        assertEquals(10, results.size)
        assertEquals(1, results.toSet().size)
        assertEquals(0, accountRepository.findById(accountId).get().balance)
        assertEquals(0, accountRepository.findById(systemId).get().balance)
        // 초기 입금 1건과 출금 1건
        assertEquals(2, transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(accountId).size)
        assertEquals(2, transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(systemId).size)
    }

    @Test
    fun `같은 계좌들의 입금, 출금, 이체를 동시에 실행해도 데드락 없이 끝나고 원장 합계가 0이다`() {
        val a = accountService.create(memberRepository.saveOwner()).id!!
        val b = accountService.create(memberRepository.saveOwner()).id!!
        val owners = listOf(a, b).associateWith { accountRepository.ownerIdOf(it) }
        val systemId = accountRepository.systemAccount().id!!
        // 실행 순서와 관계없이 잔액 부족이 나지 않을 만큼 넣어 둔다
        owners.forEach { (id, memberId) -> accountService.deposit(memberId, id, 100_000, newIdempotencyKey()) }

        val tasks =
            List(10) { i ->
                val (from, to) = if (i % 2 == 0) a to b else b to a
                val memberId = owners.getValue(from)
                listOf<() -> Any?>(
                    { accountService.deposit(memberId, from, 1_000, newIdempotencyKey()) },
                    { accountService.withdraw(memberId, from, 2_000, newIdempotencyKey()) },
                    { transferService.transfer(memberId, from, to, 100, newIdempotencyKey()) },
                )
            }.flatten()
        val errors = runConcurrently(tasks)

        assertEquals(emptyList(), errors.filterNotNull())
        // 200,000 + 입금 10,000 - 출금 20,000
        assertEquals(190_000, listOf(a, b).sumOf { accountRepository.findById(it).get().balance })
        assertEquals(-190_000, accountRepository.findById(systemId).get().balance)
    }
}
