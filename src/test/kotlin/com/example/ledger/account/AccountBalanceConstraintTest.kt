package com.example.ledger.account

import com.example.ledger.member.MemberRepository
import com.example.ledger.support.ER_CHECK_CONSTRAINT_VIOLATED
import com.example.ledger.support.assertConstraintViolation
import com.example.ledger.support.deleteAllUserAccounts
import com.example.ledger.support.resetSystemAccountBalance
import com.example.ledger.support.saveOwner
import com.example.ledger.support.systemAccount
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import kotlin.test.assertEquals

private const val BALANCE_CHECK = "ck_accounts_balance_by_type"

// Account.withdraw의 잔액 부족 검사를 거치지 않고 SQL로 직접 바꿔도, DB가 USER 계좌의 음수 잔액을 거절하는지 확인한다.
// @Transactional을 붙이지 않아 SQL마다 따로 커밋된다. 거절된 SQL 뒤의 조회는 커밋된 값을 읽는다.
@SpringBootTest
class AccountBalanceConstraintTest {
    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var memberRepository: MemberRepository

    @AfterEach
    fun cleanUp() {
        accountRepository.deleteAllUserAccounts()
        jdbcTemplate.resetSystemAccountBalance()
        // 계좌가 회원을 참조하므로(FK) 계좌를 지운 뒤 회원을 지운다
        memberRepository.deleteAllInBatch()
    }

    private fun insertUserAccount(balance: Long) =
        jdbcTemplate.update(
            "insert into accounts (balance, type, member_id) values (?, 'USER', ?)",
            balance,
            memberRepository.saveOwner(),
        )

    private fun updateBalance(
        accountId: Long,
        balance: Long,
    ) = jdbcTemplate.update("update accounts set balance = ? where id = ?", balance, accountId)

    private fun balanceOf(accountId: Long) =
        jdbcTemplate.queryForObject("select balance from accounts where id = ?", Long::class.java, accountId)

    private fun userAccountId() = accountRepository.findByTypeOrderByIdAsc(AccountType.USER).single().id!!

    @Test
    fun `USER 계좌를 음수 잔액으로 넣으면 check 제약에 걸린다`() {
        assertConstraintViolation(ER_CHECK_CONSTRAINT_VIOLATED, BALANCE_CHECK) { insertUserAccount(-1) }

        assertEquals(0, accountRepository.findByTypeOrderByIdAsc(AccountType.USER).size)
    }

    @Test
    fun `USER 계좌 잔액을 음수로 바꾸면 check 제약에 걸리고 잔액은 그대로다`() {
        insertUserAccount(1_000)
        val accountId = userAccountId()

        assertConstraintViolation(ER_CHECK_CONSTRAINT_VIOLATED, BALANCE_CHECK) { updateBalance(accountId, -1) }

        assertEquals(1_000, balanceOf(accountId))
    }

    @Test
    fun `USER 계좌 잔액은 0이 될 수 있다`() {
        insertUserAccount(1_000)
        val accountId = userAccountId()

        updateBalance(accountId, 0)

        assertEquals(0, balanceOf(accountId))
    }

    @Test
    fun `SYSTEM 계좌 잔액은 음수가 될 수 있다`() {
        val systemId = accountRepository.systemAccount().id!!

        updateBalance(systemId, -1_000)

        assertEquals(-1_000, balanceOf(systemId))
    }
}
