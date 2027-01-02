package com.example.ledger.account

import com.example.ledger.common.AccountNotFoundException
import com.example.ledger.common.IdempotencyKeyConflictException
import com.example.ledger.common.MemberNotFoundException
import com.example.ledger.common.validateIdempotencyKey
import com.example.ledger.member.MemberRepository
import com.example.ledger.transaction.Transaction
import com.example.ledger.transaction.TransactionRepository
import com.example.ledger.transaction.TransactionType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional

@Service
class AccountService(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val memberRepository: MemberRepository,
) {
    // SYSTEM 계좌는 Flyway V5가 심은 1개뿐이고 id가 바뀌지 않으므로 처음 입금하거나 출금할 때 한 번만 조회해 둔다.
    // accounts.type에는 인덱스가 없어서, 요청마다 type으로 조회하면 매번 테이블 전체를 읽는다.
    private val systemAccountId: Long by lazy { accountRepository.findIdsByType(AccountType.SYSTEM).single() }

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

    /**
     * 외부 시스템에서 USER 계좌로 들어온 입금을 쌍 기록으로 남긴다.
     * 돈이 SYSTEM 계좌에서 나와 USER 계좌로 들어간 것으로 보고, SYSTEM WITHDRAW와 USER DEPOSIT을 한 트랜잭션에서 저장한다.
     *
     * 격리 수준은 READ_COMMITTED다. 락을 얻은 뒤의 키 재조회가 먼저 커밋된 같은 키의 입금을 보게 하려고 쓴다.
     * REPEATABLE_READ에서는 첫 조회 시 생성된 read view를 그대로 읽어서, 다른 트랜잭션에서 커밋된 입금을 보지 못하고
     * DEPOSIT insert에서 유니크 제약 위반이 난다. READ_COMMITTED는 SELECT마다 read view를 새로 만든다.
     *
     * @return USER 계좌의 DEPOSIT 기록. 같은 Idempotency-Key로 이미 처리된 입금이면 그때의 기록이다.
     * @throws AccountNotFoundException 계좌가 없거나 [memberId] 회원의 계좌가 아닐 때
     * @throws IdempotencyKeyConflictException 같은 키로 처리된 기록이 입금이 아니거나 금액이 다를 때
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun deposit(
        memberId: Long,
        accountId: Long,
        amount: Long,
        idempotencyKey: String,
    ): Transaction {
        validateIdempotencyKey(idempotencyKey)
        accountRepository.validateUserAccountOwner(accountId = accountId, memberId = memberId)

        findProcessedTransaction(accountId, TransactionType.DEPOSIT, amount, idempotencyKey)?.let { return it }

        val account = findForUpdate(accountId)

        // 같은 키의 요청이 먼저 USER 락을 잡고 커밋했을 수 있으므로 락 획득 후 다시 확인한다.
        findProcessedTransaction(accountId, TransactionType.DEPOSIT, amount, idempotencyKey)?.let { return it }

        account.deposit(amount)

        // SYSTEM 계좌는 마지막에 잠근다.
        // 모든 입금과 출금이 SYSTEM 행 하나를 차례로 잠그므로, 잡고 있는 시간을 잔액 변경과 insert 두 건으로 줄인다.
        val system = findSystemAccountForUpdate()
        system.withdraw(amount)

        val systemWithdraw = record(system, TransactionType.WITHDRAW, amount)
        return record(
            account,
            TransactionType.DEPOSIT,
            amount,
            idempotencyKey = idempotencyKey,
            counterpartId = systemWithdraw.id,
        )
    }

    /**
     * USER 계좌에서 외부 시스템으로 나간 출금을 쌍 기록으로 남긴다.
     * 돈이 USER 계좌에서 나와 SYSTEM 계좌로 들어간 것으로 보고, SYSTEM DEPOSIT과 USER WITHDRAW를 한 트랜잭션에서 저장한다.
     *
     * 락 순서(USER → SYSTEM), 저장 순서(SYSTEM 기록 → USER 기록), 격리 수준(READ_COMMITTED)은 [deposit]과 같다.
     *
     * @return USER 계좌의 WITHDRAW 기록. 같은 Idempotency-Key로 이미 처리된 출금이면 그때의 기록이다.
     * @throws AccountNotFoundException 계좌가 없거나 [memberId] 회원의 계좌가 아닐 때
     * @throws IdempotencyKeyConflictException 같은 키로 처리된 기록이 출금이 아니거나 금액이 다를 때
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun withdraw(
        memberId: Long,
        accountId: Long,
        amount: Long,
        idempotencyKey: String,
    ): Transaction {
        validateIdempotencyKey(idempotencyKey)
        accountRepository.validateUserAccountOwner(accountId = accountId, memberId = memberId)

        findProcessedTransaction(accountId, TransactionType.WITHDRAW, amount, idempotencyKey)?.let { return it }

        val account = findForUpdate(accountId)

        // 원장에 기록하기 전에 다른 트랜잭션에서 처리했는지 한번더 확인한다.
        findProcessedTransaction(accountId, TransactionType.WITHDRAW, amount, idempotencyKey)?.let { return it }

        account.withdraw(amount)

        val system = findSystemAccountForUpdate()
        system.deposit(amount)

        // TODO: User 계좌 먼저 원장에 기록하고, System 계좌를 이어서 저장하도록 변경
        //   - 현재는 System 계좌부터 저장 후 User 계좌를 저장하는 구조라 System 계좌에 락이 걸린동안 2번의 Insert가 발생한다.
        //   - 이를 System 계좌를 조회하기 전에 User 계좌부터 원장에 기록하도록 바꾸면 System 계좌에 락이 걸린동안 Insert는 1번만 발생한다.
        //   - counterpart_id는 User와 System 기록을 쌍으로 저장하는 용도로, counterpart_id를 System 계좌에 저장한다고 해서 문제가 되는 곳이 없다.
        val systemDeposit = record(system, TransactionType.DEPOSIT, amount)
        return record(
            account,
            TransactionType.WITHDRAW,
            amount,
            idempotencyKey = idempotencyKey,
            counterpartId = systemDeposit.id,
        )
    }

    @Transactional(readOnly = true)
    fun getAccount(
        memberId: Long,
        accountId: Long,
    ): Account {
        accountRepository.validateUserAccountOwner(accountId = accountId, memberId = memberId)
        return accountRepository.findById(accountId).orElseThrow { AccountNotFoundException(accountId) }
    }

    @Transactional(readOnly = true)
    fun getTransactions(
        memberId: Long,
        accountId: Long,
        type: TransactionType?,
    ): List<Transaction> {
        accountRepository.validateUserAccountOwner(accountId = accountId, memberId = memberId)

        return if (type == null) { // type이 null이면 필터 없이 입금과 출금 둘 다 조회한다.
            transactionRepository.findByAccountIdOrderByCreatedAtDescIdDesc(accountId)
        } else { // 입금 or 출금 중 하나만 조회한다.
            transactionRepository.findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(accountId, type)
        }
    }

    private fun findForUpdate(accountId: Long): Account =
        accountRepository.findByIdForUpdate(accountId) ?: throw AccountNotFoundException(accountId)

    // SYSTEM 계좌는 id로만 잠근다. type 조건으로 FOR UPDATE를 걸면 인덱스가 없어 스캔한 모든 계좌 행이 잠긴다.
    private fun findSystemAccountForUpdate(): Account =
        accountRepository.findByIdForUpdate(systemAccountId)
            ?: throw IllegalStateException("SYSTEM 계좌(id: $systemAccountId)가 없습니다.")

    /**
     * USER 계좌와 Idempotency-Key로 이미 처리된 입금이나 출금 기록을 찾는다.
     *
     * @return 기록이 없으면 null, 같은 요청이 처리됐으면 그때의 USER 계좌 기록
     * @throws IdempotencyKeyConflictException 같은 키로 처리된 기록이 지금 요청과 다를 때
     */
    private fun findProcessedTransaction(
        accountId: Long,
        type: TransactionType,
        amount: Long,
        idempotencyKey: String,
    ): Transaction? {
        val processed = transactionRepository.findByAccountIdAndIdempotencyKey(accountId, idempotencyKey) ?: return null
        if (processed.type != type || processed.amount != amount) {
            throw IdempotencyKeyConflictException(idempotencyKey)
        }
        return processed
    }

    // 잔액 변경과 거래 기록을 한 트랜잭션에서 저장한다.
    private fun record(
        account: Account,
        type: TransactionType,
        amount: Long,
        idempotencyKey: String? = null,
        counterpartId: Long? = null,
    ): Transaction =
        transactionRepository.save(
            Transaction(
                accountId = account.id!!,
                type = type,
                amount = amount,
                balanceAfter = account.balance,
                idempotencyKey = idempotencyKey,
                counterpartId = counterpartId,
            ),
        )
}
