package com.example.ledger.transaction

import com.example.ledger.account.AccountRepository
import com.example.ledger.support.deleteAllTransactions
import com.example.ledger.support.systemAccount
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/** MySQL 오류 코드: signal로 발생시킨 사용자 정의 오류 */
private const val ER_SIGNAL_EXCEPTION = 1644
private const val UPDATE_BLOCKED = "원장 기록은 수정할 수 없습니다"
private const val DELETE_BLOCKED = "원장 기록은 삭제할 수 없습니다"

// 저장된 거래 기록은 SQL로도 애플리케이션 코드로도 수정하거나 삭제할 수 없는지 확인한다.
// @Transactional을 붙이지 않아 SQL마다 따로 커밋된다. 거절된 SQL 뒤의 조회는 커밋된 값을 읽는다.
@SpringBootTest
class TransactionImmutabilityTest {
    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var transactionRepository: TransactionRepository

    private lateinit var saved: List<Map<String, Any?>>
    private var firstId: Long = 0

    @BeforeEach
    fun saveTransactions() {
        val accountId = accountRepository.systemAccount().id!!
        firstId = transactionRepository.save(newTransaction(accountId)).id!!
        transactionRepository.save(newTransaction(accountId, counterpartId = firstId))
        saved = rows()
        assertEquals(2, saved.size)
    }

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.deleteAllTransactions()
    }

    private fun newTransaction(
        accountId: Long,
        counterpartId: Long? = null,
    ) = Transaction(
        accountId = accountId,
        type = TransactionType.DEPOSIT,
        amount = 1_000,
        balanceAfter = 1_000,
        counterpartId = counterpartId,
    )

    private fun rows() = jdbcTemplate.queryForList("select * from transactions order by id")

    private fun assertBlocked(
        message: String,
        statement: () -> Unit,
    ) {
        val e = assertFailsWith<DataAccessException> { statement() }
        val sqlException = assertIs<SQLException>(e.mostSpecificCause)
        assertEquals(ER_SIGNAL_EXCEPTION, sqlException.errorCode, sqlException.message)
        assertEquals("45000", sqlException.sqlState)
        assertEquals(message, sqlException.message)
        assertEquals(saved, rows())
    }

    @Test
    fun `SQL로 거래 기록 한 건을 수정할 수 없다`() {
        assertBlocked(UPDATE_BLOCKED) {
            jdbcTemplate.update("update transactions set amount = 2000 where id = ?", firstId)
        }
    }

    @Test
    fun `SQL로 거래 기록 전체를 수정할 수 없다`() {
        assertBlocked(UPDATE_BLOCKED) { jdbcTemplate.update("update transactions set amount = 2000") }
    }

    // 짝이 참조하지 않는 마지막 기록도 거절되어야 FK가 아니라 트리거가 막은 것이다.
    @Test
    fun `SQL로 거래 기록 한 건을 삭제할 수 없다`() {
        assertBlocked(DELETE_BLOCKED) { jdbcTemplate.update("delete from transactions where id > ?", firstId) }
    }

    @Test
    fun `SQL로 거래 기록 전체를 삭제할 수 없다`() {
        assertBlocked(DELETE_BLOCKED) { jdbcTemplate.update("delete from transactions order by id desc") }
    }

    @Test
    fun `리포지토리로 거래 기록을 수정할 수 없다`() {
        val changed =
            Transaction(
                id = firstId,
                accountId = accountRepository.systemAccount().id!!,
                type = TransactionType.DEPOSIT,
                amount = 2_000,
                balanceAfter = 2_000,
            )

        assertBlocked(UPDATE_BLOCKED) { transactionRepository.save(changed) }
    }

    @Test
    fun `리포지토리로 거래 기록을 삭제할 수 없다`() {
        assertBlocked(DELETE_BLOCKED) { transactionRepository.deleteAllInBatch() }
    }
}
