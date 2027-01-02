package com.example.ledger.account

import com.example.ledger.common.BalanceOutOfRangeException
import com.example.ledger.common.InsufficientBalanceException
import com.example.ledger.member.Member
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// 스프링 없이 엔티티 객체만 검증한다. 도메인 규칙은 DB나 웹과 무관하므로 빠르게 돌 수 있다.
class AccountTest {
    private fun member() = Member(name = "소유자", email = "owner@example.com", emailVerified = true)

    @Test
    fun `주생성자로 만든 계좌는 USER 계좌다`() {
        val account = Account(member = member())
        assertEquals(AccountType.USER, account.type)
        assertEquals(false, account.isSystem)
    }

    @Test
    fun `소유 회원 없이 계좌를 만들면 거부한다`() {
        // 주생성자는 USER 계좌 개설 전용이므로 member = null인 계좌를 코드로 만들 수 없다
        assertFailsWith<IllegalArgumentException> { Account(member = null) }
    }

    @Test
    fun `입금하면 잔액이 늘어난다`() {
        val account = Account(member = member(), balance = 1_000)
        account.deposit(500)
        assertEquals(1_500, account.balance)
    }

    @Test
    fun `출금하면 잔액이 줄어든다`() {
        val account = Account(member = member(), balance = 1_000)
        account.withdraw(300)
        assertEquals(700, account.balance)
    }

    @Test
    fun `잔액 전부를 출금할 수 있다`() {
        // 경계값: amount == balance는 허용되어야 한다
        val account = Account(member = member(), balance = 1_000)
        account.withdraw(1_000)
        assertEquals(0, account.balance)
    }

    @Test
    fun `잔액보다 큰 금액을 출금하면 예외가 나고 잔액은 그대로다`() {
        val account = Account(member = member(), balance = 1_000)
        assertFailsWith<InsufficientBalanceException> { account.withdraw(1_001) }
        // 예외만 확인하면 '차감 후 예외' 버그를 놓친다. 잔액 불변까지 확인한다.
        assertEquals(1_000, account.balance)
    }

    @ParameterizedTest
    @ValueSource(longs = [0, -1, -1_000])
    fun `0 이하 금액 입금은 거부한다`(amount: Long) {
        val account = Account(member = member(), balance = 1_000)
        assertFailsWith<IllegalArgumentException> { account.deposit(amount) }
        assertEquals(1_000, account.balance)
    }

    @ParameterizedTest
    @ValueSource(longs = [0, -1, -1_000])
    fun `0 이하 금액 출금은 거부한다`(amount: Long) {
        val account = Account(member = member(), balance = 1_000)
        assertFailsWith<IllegalArgumentException> { account.withdraw(amount) }
        assertEquals(1_000, account.balance)
    }

    @Test
    fun `1억원은 출금할 수 있고 1억원을 넘으면 거부한다`() {
        val account = Account(member = member(), balance = 200_000_001)
        val e = assertFailsWith<IllegalArgumentException> { account.withdraw(100_000_001) }
        assertEquals("금액은 1원 이상 1억원 이하여야 합니다. (요청: 100000001)", e.message)
        assertEquals(200_000_001, account.balance)

        account.withdraw(100_000_000)
        assertEquals(100_000_001, account.balance)
    }

    @Test
    fun `입금은 1억원을 넘어도 허용한다`() {
        val account = Account(member = member())
        account.deposit(100_000_001)
        assertEquals(100_000_001, account.balance)
    }

    @Test
    fun `잔액이 Long 최댓값이 되는 입금은 허용하고, 넘으면 예외가 나며 잔액은 그대로다`() {
        val account = Account(member = member(), balance = Long.MAX_VALUE - 1)
        account.deposit(1)
        assertEquals(Long.MAX_VALUE, account.balance)

        assertFailsWith<BalanceOutOfRangeException> { account.deposit(1) }
        assertEquals(Long.MAX_VALUE, account.balance)
    }
}
