package com.example.ledger.transfer

import com.example.ledger.account.Account
import com.example.ledger.account.AccountRepository
import com.example.ledger.common.AccountNotFoundException
import com.example.ledger.transaction.Transaction
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class TransferService(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
) {
    @Transactional
    fun transfer(
        fromAccountId: Long,
        toAccountId: Long,
        amount: Long,
    ): TransferResult {
        // 같은 계좌 이체는 잔액이 그대로인데 거래 기록만 2건 생기므로 락을 잡기 전에 거절한다.
        require(fromAccountId != toAccountId) { "같은 계좌로는 이체할 수 없습니다." }

        // 여러 트랜잭션이 동시에 발생할 때 데드락 방지를 위해 계좌 ID가 작은 것부터 Lock을 건다.
        // A -> B, B -> A 로 입금이 동시에 발생할 때, 출금할 계좌에 먼저 Lock을 걸면 데드락이 발생한다.
        // 위 케이스에서 출금할 계좌인 A와 B에 Lock을 걸면, A -> B 케이스에서 A에는 Lock을 걸었는데 B에는 다른 트랜잭션에서 Lock을 걸어 데드락이 발생한다.
        val firstId = minOf(fromAccountId, toAccountId)
        val secondId = maxOf(fromAccountId, toAccountId)
        val first = findForUpdate(firstId)
        val second = findForUpdate(secondId)
        val from = if (first.id == fromAccountId) first else second
        val to = if (first.id == toAccountId) first else second

        from.withdraw(amount)
        to.deposit(amount)

        return TransferResult(
            transferOut = record(from, TransactionType.TRANSFER_OUT, amount),
            transferIn = record(to, TransactionType.TRANSFER_IN, amount),
        )
    }

    private fun findForUpdate(accountId: Long): Account =
        accountRepository.findByIdForUpdate(accountId) ?: throw AccountNotFoundException(accountId)

    private fun record(
        account: Account,
        type: TransactionType,
        amount: Long,
    ): Transaction =
        transactionRepository.save(
            Transaction(accountId = account.id!!, type = type, amount = amount, balanceAfter = account.balance),
        )
}

data class TransferResult(
    val transferOut: Transaction,
    val transferIn: Transaction,
)
