package com.example.ledger.transaction

import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountService
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.ER_CHECK_CONSTRAINT_VIOLATED
import com.example.ledger.support.ER_DUP_ENTRY
import com.example.ledger.support.ER_NO_REFERENCED_ROW
import com.example.ledger.support.ER_ROW_IS_REFERENCED
import com.example.ledger.support.assertConstraintViolation
import com.example.ledger.support.deleteAllTransactions
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.saveOwner
import com.example.ledger.support.systemAccount
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import kotlin.test.assertEquals

private const val AMOUNT_CHECK = "ck_transactions_amount_positive"
private const val TYPE_CHECK = "ck_transactions_type"
private const val ACCOUNT_FK = "fk_transactions_account"
private const val COUNTERPART_FK = "fk_transactions_counterpart"
private const val COUNTERPART_UNIQUE = "uk_transactions_counterpart_id"

// 서비스 검사를 거치지 않고 SQL로 직접 넣어도, DB가 거래 기록의 계좌, 유형, 금액, 쌍 기록 연결 규칙을 강제하는지 확인한다.
// @Transactional을 붙이지 않아 SQL마다 따로 커밋된다. 거절된 SQL 뒤의 조회는 커밋된 값을 읽는다.
@SpringBootTest
class TransactionConstraintTest {
    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var memberRepository: MemberRepository

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.deleteAllTransactions()
        accountRepository.deleteAllUserAccounts()
        memberRepository.deleteAllInBatch()
    }

    private fun insertTransaction(
        accountId: Long = accountRepository.systemAccount().id!!,
        type: String = "DEPOSIT",
        amount: Long = 1_000,
        counterpartId: Long? = null,
    ) = jdbcTemplate.update(
        """
        insert into transactions (account_id, type, amount, balance_after, created_at, counterpart_id)
        values (?, ?, ?, 0, now(6), ?)
        """.trimIndent(),
        accountId,
        type,
        amount,
        counterpartId,
    )

    private fun transactionCount() = jdbcTemplate.queryForObject("select count(*) from transactions", Long::class.java)

    private fun lastTransactionId() =
        jdbcTemplate.queryForObject("select max(id) from transactions", Long::class.java)!!

    @Test
    fun `account_id가 없는 계좌를 가리키면 FK 제약에 걸린다`() {
        assertConstraintViolation(ER_NO_REFERENCED_ROW, ACCOUNT_FK) { insertTransaction(accountId = 999_999_999) }

        assertEquals(0, transactionCount())
    }

    @Test
    fun `거래 기록이 있는 계좌는 삭제할 수 없다`() {
        val accountId = accountService.create(memberRepository.saveOwner()).id!!
        insertTransaction(accountId = accountId)

        assertConstraintViolation(ER_ROW_IS_REFERENCED, ACCOUNT_FK) {
            jdbcTemplate.update("delete from accounts where id = ?", accountId)
        }

        assertEquals(1, transactionCount())
    }

    // enum에 상수를 추가하고 check 제약을 바꾸지 않으면 이 테스트가 실패한다.
    @ParameterizedTest
    @EnumSource(TransactionType::class)
    fun `TransactionType의 모든 상수는 type으로 저장된다`(type: TransactionType) {
        insertTransaction(type = type.name)

        assertEquals(1, transactionCount())
    }

    @ParameterizedTest
    @ValueSource(strings = ["TRANSFER", "deposit", ""])
    fun `type이 TransactionType 상수 이름과 다르면 check 제약에 걸린다`(type: String) {
        assertConstraintViolation(ER_CHECK_CONSTRAINT_VIOLATED, TYPE_CHECK) { insertTransaction(type = type) }

        assertEquals(0, transactionCount())
    }

    @ParameterizedTest
    @ValueSource(longs = [0, -1])
    fun `amount가 0 이하인 기록은 check 제약에 걸린다`(amount: Long) {
        assertConstraintViolation(ER_CHECK_CONSTRAINT_VIOLATED, AMOUNT_CHECK) { insertTransaction(amount = amount) }

        assertEquals(0, transactionCount())
    }

    @Test
    fun `counterpart_id가 없는 거래 기록을 가리키면 FK 제약에 걸린다`() {
        assertConstraintViolation(
            ER_NO_REFERENCED_ROW,
            COUNTERPART_FK,
        ) { insertTransaction(counterpartId = 999_999_999) }

        assertEquals(0, transactionCount())
    }

    @Test
    fun `counterpart_id는 null이거나 존재하는 거래 기록의 id면 저장된다`() {
        insertTransaction(counterpartId = null)
        insertTransaction(counterpartId = lastTransactionId())

        assertEquals(2, transactionCount())
    }

    @Test
    fun `두 기록이 같은 counterpart_id를 가리키면 유니크 제약에 걸린다`() {
        insertTransaction()
        val referencedId = lastTransactionId()
        insertTransaction(counterpartId = referencedId)

        assertConstraintViolation(ER_DUP_ENTRY, COUNTERPART_UNIQUE) { insertTransaction(counterpartId = referencedId) }

        assertEquals(2, transactionCount())
    }

    @Test
    fun `counterpart_id가 null인 기록은 여러 건 저장된다`() {
        insertTransaction(counterpartId = null)
        insertTransaction(counterpartId = null)

        assertEquals(2, transactionCount())
    }

    @Test
    fun `다른 기록이 counterpart_id로 가리키는 기록은 삭제할 수 없다`() {
        insertTransaction()
        val referencedId = lastTransactionId()
        insertTransaction(counterpartId = referencedId)

        assertConstraintViolation(ER_ROW_IS_REFERENCED, COUNTERPART_FK) {
            jdbcTemplate.update("delete from transactions where id = ?", referencedId)
        }

        assertEquals(2, transactionCount())
    }
}
