package com.example.ledger.account

import com.example.ledger.common.AccountNotFoundException
import com.example.ledger.common.MemberNotFoundException
import com.example.ledger.common.SystemAccountNotAllowedException
import com.example.ledger.member.MemberRepository
import com.example.ledger.transaction.Transaction
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AccountService(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val memberRepository: MemberRepository,
) {
    @Transactional
    fun create(memberId: Long): Account {
        val member = memberRepository.findById(memberId).orElseThrow { MemberNotFoundException(memberId) }
        return accountRepository.save(Account(member = member))
    }

    @Transactional(readOnly = true)
    fun getAccountsOfMember(memberId: Long): List<Account> {
        if (!memberRepository.existsById(memberId)) throw MemberNotFoundException(memberId)
        return accountRepository.findByMemberIdOrderByIdAsc(memberId)
    }

    @Transactional
    fun deposit(
        accountId: Long,
        amount: Long,
    ): Transaction {
        // 비관적 락 사용 시, 트랜잭션을 사용해야 트랜잭션 종료 시 락이 반환된다.
        // 트랜잭션 없이 비관적 락 사용 시, 조회와 동시에 락을 바로 반환하므로 다른 트랜잭션에서 동일한 값을 읽는 문제 발생할 수 있다.
        val account = findUserAccountForUpdate(accountId)
        account.deposit(amount)
        return record(account, TransactionType.DEPOSIT, amount)
    }

    @Transactional
    fun withdraw(
        accountId: Long,
        amount: Long,
    ): Transaction {
        val account = findUserAccountForUpdate(accountId)
        account.withdraw(amount)
        return record(account, TransactionType.WITHDRAW, amount)
    }

    @Transactional(readOnly = true)
    fun getAccount(accountId: Long): Account =
        accountRepository.findById(accountId).orElseThrow { AccountNotFoundException(accountId) }

    @Transactional(readOnly = true)
    fun getTransactions(
        accountId: Long,
        type: TransactionType?,
    ): List<Transaction> {
        if (!accountRepository.existsById(accountId)) throw AccountNotFoundException(accountId)

        return if (type == null) { // type이 null이면 필터 없이 입금과 출금 둘 다 조회한다.
            transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(accountId)
        } else { // 입금 or 출금 중 하나만 조회한다.
            transactionRepository.findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(accountId, type)
        }
    }

    // 외부 시스템을 통한 입금과 출금은 USER 계좌에만 허용한다.
    private fun findUserAccountForUpdate(accountId: Long): Account {
        val account = accountRepository.findByIdForUpdate(accountId) ?: throw AccountNotFoundException(accountId)
        if (account.isSystem) throw SystemAccountNotAllowedException(accountId)
        return account
    }

    // 잔액 변경과 거래 기록을 한 트랜잭션에서 저장한다.
    private fun record(
        account: Account,
        type: TransactionType,
        amount: Long,
    ): Transaction =
        transactionRepository.save(
            Transaction(accountId = account.id!!, type = type, amount = amount, balanceAfter = account.balance),
        )
}
