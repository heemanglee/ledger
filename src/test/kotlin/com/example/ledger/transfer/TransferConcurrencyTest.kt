package com.example.ledger.transfer

import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountService
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.deleteAllTransactions
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.newIdempotencyKey
import com.example.ledger.support.resetSystemAccountBalance
import com.example.ledger.support.saveOwner
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
class TransferConcurrencyTest {
    @Autowired lateinit var transferService: TransferService

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var transactionRepository: TransactionRepository

    @Autowired lateinit var jdbcTemplate: JdbcTemplate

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

    @Test
    fun `A에서 B, B에서 A 이체를 동시에 실행해도 데드락 없이 끝나고 잔액 합이 유지된다`() {
        val ownerOfA = memberRepository.saveOwner()
        val ownerOfB = memberRepository.saveOwner()
        val a = accountService.create(ownerOfA).id!!
        val b = accountService.create(ownerOfB).id!!
        accountService.deposit(ownerOfA, a, 100_000, newIdempotencyKey())
        accountService.deposit(ownerOfB, b, 100_000, newIdempotencyKey())

        // 방향마다 같은 횟수를 실행한다. 잔액이 충분하므로 모든 이체가 성공해야 한다.
        val perDirection = 50
        val total = perDirection * 2
        val amount = 1_000L
        val executor = Executors.newFixedThreadPool(total)
        val ready = CountDownLatch(total)
        val start = CountDownLatch(1)
        val done = CountDownLatch(total)
        // 실패 원인을 assert 메시지에 보여 주기 위해 예외를 모은다
        val errors = ConcurrentLinkedQueue<Throwable>()

        repeat(total) { i ->
            // 짝수 번째는 A→B, 홀수 번째는 B→A로 섞어서 두 방향 요청이 같은 시점에 겹치게 한다
            val (from, to) = if (i % 2 == 0) a to b else b to a
            val memberId = if (from == a) ownerOfA else ownerOfB
            executor.submit {
                try {
                    ready.countDown()
                    start.await()
                    transferService.transfer(memberId, from, to, amount, UUID.randomUUID().toString())
                } catch (e: Throwable) {
                    errors.add(e)
                } finally {
                    done.countDown()
                }
            }
        }

        ready.await()
        start.countDown()
        // 데드락이 생기면 done이 0이 되지 않으므로 제한 시간 안에 끝나는지로 데드락 여부를 판단한다.
        // DB가 데드락을 감지해 한쪽을 실패시키는 경우는 errors에 잡혀 아래 검증에서 실패한다.
        assertTrue(done.await(30, TimeUnit.SECONDS), "이체 작업이 시간 안에 끝나지 않았습니다 (데드락 의심)")
        executor.shutdown()

        assertTrue(errors.isEmpty(), "예외가 발생했습니다: ${errors.map { it.toString() }.distinct()}")

        val balanceA = accountRepository.findById(a).get().balance
        val balanceB = accountRepository.findById(b).get().balance
        assertEquals(200_000, balanceA + balanceB, "두 계좌 잔액 합이 변했습니다")
        // 양방향 횟수와 금액이 같으므로 각 계좌는 처음 잔액으로 돌아와야 한다
        assertEquals(100_000, balanceA)
        assertEquals(100_000, balanceB)

        // 이체 1건마다 TRANSFER_OUT과 TRANSFER_IN이 한 건씩 기록되었는지 확인한다
        for (id in listOf(a, b)) {
            assertEquals(
                perDirection,
                transactionRepository
                    .findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(
                        id,
                        TransactionType.TRANSFER_OUT,
                    ).size,
            )
            assertEquals(
                perDirection,
                transactionRepository
                    .findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(
                        id,
                        TransactionType.TRANSFER_IN,
                    ).size,
            )
        }
    }
}
