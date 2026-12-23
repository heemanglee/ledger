package com.example.ledger.support

import com.example.ledger.account.AccountType
import com.example.ledger.transaction.TransactionType
import org.springframework.jdbc.core.JdbcTemplate
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

data class AccountRow(
    val id: Long,
    val type: AccountType,
    val balance: Long,
)

data class TransactionRow(
    val id: Long,
    val accountId: Long,
    val type: TransactionType,
    val amount: Long,
    val balanceAfter: Long,
    val idempotencyKey: String?,
    val counterpartId: Long?,
) {
    /** 계좌 잔액에 더할 값. 들어온 돈은 +, 나간 돈은 -다. */
    val signedAmount: Long
        get() =
            when (type) {
                TransactionType.DEPOSIT, TransactionType.TRANSFER_IN -> amount
                TransactionType.WITHDRAW, TransactionType.TRANSFER_OUT -> -amount
            }
}

/** 한 시점의 전체 계좌와 전체 거래 기록. 둘 다 id 오름차순이다. */
data class LedgerSnapshot(
    val accounts: List<AccountRow>,
    val transactions: List<TransactionRow>,
) {
    fun balanceOf(accountId: Long): Long = accounts.single { it.id == accountId }.balance

    fun systemBalance(): Long = accounts.single { it.type == AccountType.SYSTEM }.balance
}

/** 엔티티와 영속성 컨텍스트를 거치지 않고 DB에 저장된 값을 그대로 읽는다. */
fun JdbcTemplate.readLedger() =
    LedgerSnapshot(
        accounts =
            query("select id, type, balance from accounts order by id") { rs, _ ->
                AccountRow(rs.getLong("id"), AccountType.valueOf(rs.getString("type")), rs.getLong("balance"))
            },
        transactions =
            query(
                """
                select id, account_id, type, amount, balance_after, idempotency_key, counterpart_id
                from transactions order by id
                """.trimIndent(),
            ) { rs, _ ->
                TransactionRow(
                    id = rs.getLong("id"),
                    accountId = rs.getLong("account_id"),
                    type = TransactionType.valueOf(rs.getString("type")),
                    amount = rs.getLong("amount"),
                    balanceAfter = rs.getLong("balance_after"),
                    idempotencyKey = rs.getString("idempotency_key"),
                    counterpartId = rs.getObject("counterpart_id", java.lang.Long::class.java)?.toLong(),
                )
            },
    )

/** 원장 전체가 네 가지 불변 조건을 만족하는지 확인하고, 확인한 시점의 원장을 돌려준다. */
fun JdbcTemplate.assertLedgerConsistent(): LedgerSnapshot {
    val ledger = readLedger()
    assertBalancesRebuiltFromTransactions(ledger)
    assertEquals(0, ledger.accounts.sumOf { it.balance }, "USER와 SYSTEM을 합친 전체 잔액은 0이어야 한다")
    assertPairs(ledger)
    assertBalanceAfterContinuity(ledger)
    return ledger
}

private fun assertBalancesRebuiltFromTransactions(ledger: LedgerSnapshot) {
    // 없는 계좌의 기록은 fk_transactions_account가 막는다. 그래도 있으면 아래의 계좌별 비교에서 빠지므로 먼저 확인한다.
    val accountIds = ledger.accounts.map { it.id }.toSet()
    assertEquals(emptyList(), ledger.transactions.filter { it.accountId !in accountIds }, "없는 계좌의 거래 기록")

    val rebuilt = ledger.transactions.groupBy { it.accountId }.mapValues { (_, rows) -> rows.sumOf { it.signedAmount } }
    ledger.accounts.forEach {
        assertEquals(rebuilt[it.id] ?: 0, it.balance, "거래 기록의 합과 저장된 잔액이 다르다: $it")
    }
}

/**
 * 짝의 첫 번째 기록은 counterpart_id가 null이고, 두 번째 기록만 첫 번째 기록의 id를 가리킨다.
 * 두 번째 기록에서는 상대의 종류와 금액을 확인하고, 첫 번째 기록에서는 자신을 가리키는 기록이 정확히 1건인지 확인한다.
 * 그래서 모든 기록이 정확히 한 쌍에 속하는지 알 수 있다.
 */
private fun assertPairs(ledger: LedgerSnapshot) {
    val accountTypes = ledger.accounts.associate { it.id to it.type }
    val transactions = ledger.transactions.associateBy { it.id }
    val (firsts, seconds) = ledger.transactions.partition { it.counterpartId == null }

    fun kindOf(row: TransactionRow) = accountTypes.getValue(row.accountId) to row.type

    seconds.forEach { second ->
        val first = assertNotNull(transactions[second.counterpartId], "상대 기록이 없다: $second")
        val expectedFirstKind =
            when (kindOf(second)) {
                AccountType.USER to TransactionType.DEPOSIT -> AccountType.SYSTEM to TransactionType.WITHDRAW
                AccountType.USER to TransactionType.WITHDRAW -> AccountType.SYSTEM to TransactionType.DEPOSIT
                AccountType.USER to TransactionType.TRANSFER_IN -> AccountType.USER to TransactionType.TRANSFER_OUT
                else -> error("counterpart_id를 가질 수 없는 기록이다: $second")
            }
        assertEquals(expectedFirstKind, kindOf(first), "짝의 종류가 맞지 않는다: $first, $second")
        assertEquals(first.amount, second.amount, "짝의 금액이 다르다: $first, $second")
        assertEquals(0, first.signedAmount + second.signedAmount, "짝의 부호가 반대가 아니다: $first, $second")
        assertNotEquals(first.accountId, second.accountId, "짝의 두 기록이 같은 계좌에 있다: $first, $second")
    }

    // TRANSFER_OUT도 이체 쌍의 첫 번째 기록이므로 counterpart_id가 null이다.
    val firstKinds =
        setOf(
            AccountType.SYSTEM to TransactionType.WITHDRAW,
            AccountType.SYSTEM to TransactionType.DEPOSIT,
            AccountType.USER to TransactionType.TRANSFER_OUT,
        )
    val referenceCounts = seconds.groupingBy { it.counterpartId }.eachCount()
    firsts.forEach { first ->
        assertTrue(kindOf(first) in firstKinds, "counterpart_id가 null이면 안 되는 기록이다: $first")
        assertEquals(1, referenceCounts[first.id] ?: 0, "이 기록을 가리키는 상대 기록은 1건이어야 한다: $first")
    }
}

private fun assertBalanceAfterContinuity(ledger: LedgerSnapshot) {
    ledger.transactions.groupBy { it.accountId }.values.forEach { rows ->
        rows.fold(0L) { previous, row ->
            assertEquals(previous + row.signedAmount, row.balanceAfter, "직전 잔액($previous)에서 이어지지 않는다: $row")
            row.balanceAfter
        }
    }
}
