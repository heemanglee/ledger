package com.example.ledger.account

import com.example.ledger.common.AccountNotFoundException
import com.example.ledger.transaction.Transaction
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AccountService(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
) {
    @Transactional
    fun create(): Account = accountRepository.save(Account())

    @Transactional
    fun deposit(accountId: Long, amount: Long): Transaction {
        // 비관적 락 사용 시, 트랜잭션을 사용해야 트랜잭션 종료 시 락이 반환된다.
        // 트랜잭션 없이 비관적 락 사용 시, 조회와 동시에 락을 바로 반환하므로 다른 트랜잭션에서 동일한 값을 읽는 문제 발생할 수 있다.
        val account = findForUpdate(accountId)
        account.deposit(amount)
        return record(account, TransactionType.DEPOSIT, amount)
    }

    @Transactional
    fun withdraw(accountId: Long, amount: Long): Transaction {
        val account = findForUpdate(accountId)
        account.withdraw(amount)
        return record(account, TransactionType.WITHDRAW, amount)
    }

    @Transactional(readOnly = true)
    fun getAccount(accountId: Long): Account =
        accountRepository.findById(accountId).orElseThrow { AccountNotFoundException(accountId) }

    @Transactional(readOnly = true)
    fun getTransactions(accountId: Long): List<Transaction> {
        if (!accountRepository.existsById(accountId)) throw AccountNotFoundException(accountId)
        return transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(accountId)
    }

    private fun findForUpdate(accountId: Long): Account =
        accountRepository.findByIdForUpdate(accountId) ?: throw AccountNotFoundException(accountId)

    // 잔액 변경과 거래 기록을 한 트랜잭션에서 저장한다.
    private fun record(account: Account, type: TransactionType, amount: Long): Transaction =
        transactionRepository.save(
            Transaction(accountId = account.id!!, type = type, amount = amount, balanceAfter = account.balance),
        )
}
