package com.example.ledger.transfer

import com.example.ledger.account.Account
import com.example.ledger.account.AccountRepository
import com.example.ledger.common.AccountNotFoundException
import com.example.ledger.common.IdempotencyKeyConflictException
import com.example.ledger.common.SystemAccountNotAllowedException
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
        idempotencyKey: String,
    ): TransferResult {
        require(idempotencyKey.isNotBlank()) { "Idempotency-Key는 필수 값입니다." }
        // transactions.idempotency_key 컬럼은 varchar(255)이다
        require(idempotencyKey.length <= MAX_IDEMPOTENCY_KEY_LENGTH) {
            "Idempotency-Key는 ${MAX_IDEMPOTENCY_KEY_LENGTH}자 이하여야 합니다."
        }
        // 같은 계좌 이체는 잔액이 그대로인데 거래 기록만 2건 생기므로 락을 잡기 전에 거절한다.
        require(fromAccountId != toAccountId) { "같은 계좌로는 이체할 수 없습니다." }

        // 1. 이미 처리된 키면 락을 잡지 않고 처음 결과를 돌려준다
        findTransferByIdempotencyKey(fromAccountId, toAccountId, amount, idempotencyKey)?.let { return it }

        // 2. 여러 트랜잭션이 동시에 발생할 때 데드락 방지를 위해 계좌 ID가 작은 것부터 Lock을 건다.
        // A -> B, B -> A 로 입금이 동시에 발생할 때, 출금할 계좌에 먼저 Lock을 걸면 데드락이 발생한다.
        // 위 케이스에서 출금할 계좌인 A와 B에 Lock을 걸면, A -> B 케이스에서 A에는 Lock을 걸었는데 B에는 다른 트랜잭션에서 Lock을 걸어 데드락이 발생한다.
        val firstId = minOf(fromAccountId, toAccountId)
        val secondId = maxOf(fromAccountId, toAccountId)
        val first = findForUpdate(firstId)
        val second = findForUpdate(secondId)
        val from = if (first.id == fromAccountId) first else second
        val to = if (first.id == toAccountId) first else second

        // 3. 락 획득 후 같은 idempotency_key 요청이 처리됐을 수 있으므로 중복 여부를 다시 확인한다
        findTransferByIdempotencyKey(fromAccountId, toAccountId, amount, idempotencyKey)?.let { return it }

        // 4. 외부 시스템을 통한 이체는 USER 계좌끼리만 허용한다.
        if (from.isSystem) throw SystemAccountNotAllowedException(fromAccountId)
        if (to.isSystem) throw SystemAccountNotAllowedException(toAccountId)

        // 5. 중복된 거래 이력이 없다면 이체를 진행한다
        from.withdraw(amount)
        to.deposit(amount)

        val transferOut = record(from, TransactionType.TRANSFER_OUT, amount, idempotencyKey = idempotencyKey)
        val transferIn = record(to, TransactionType.TRANSFER_IN, amount, transferOutId = transferOut.id)
        return TransferResult(transferOut, transferIn)
    }

    /**
     * 출금 계좌와 Idempotency-Key로 이미 처리된 이체 기록을 찾는다.
     *
     * @return 거래 이력이 없다면 null, 동일한 요청이 처리되었다면 해당 결과
     * @throws IdempotencyKeyConflictException Idempotency-Key로 조회된 거래 이력이 현재 요청 정보와 다를 때
     */
    private fun findTransferByIdempotencyKey(
        fromAccountId: Long,
        toAccountId: Long,
        amount: Long,
        idempotencyKey: String,
    ): TransferResult? {
        val transferOut =
            transactionRepository.findByAccountIdAndIdempotencyKey(fromAccountId, idempotencyKey) ?: return null

        // type=TRANSFER_IN 레코드에만 transfer_out_id가 기록된다.
        // TRANSFER_OUT과 TRANSFER_IN은 한 트랜잭션에서 함께 저장되므로 짝이 없으면 데이터가 깨진 것이다.
        val transferIn =
            transactionRepository.findByTransferOutId(transferOut.id!!)
                ?: throw IllegalStateException("TRANSFER_OUT(id: ${transferOut.id})의 짝인 TRANSFER_IN이 없습니다.")

        if (transferIn.accountId != toAccountId || transferOut.amount != amount) {
            throw IdempotencyKeyConflictException(idempotencyKey)
        }
        return TransferResult(transferOut, transferIn)
    }

    private fun findForUpdate(accountId: Long): Account =
        accountRepository.findByIdForUpdate(accountId) ?: throw AccountNotFoundException(accountId)

    private fun record(
        account: Account,
        type: TransactionType,
        amount: Long,
        idempotencyKey: String? = null,
        transferOutId: Long? = null,
    ): Transaction =
        transactionRepository.save(
            Transaction(
                accountId = account.id!!,
                type = type,
                amount = amount,
                balanceAfter = account.balance,
                idempotencyKey = idempotencyKey,
                transferOutId = transferOutId,
            ),
        )

    companion object {
        const val MAX_IDEMPOTENCY_KEY_LENGTH = 255
    }
}

data class TransferResult(
    val transferOut: Transaction,
    val transferIn: Transaction,
)
