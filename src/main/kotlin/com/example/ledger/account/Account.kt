package com.example.ledger.account

import com.example.ledger.common.InsufficientBalanceException
import com.example.ledger.member.Member
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table

@Entity
@Table(name = "accounts")
class Account(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id")
    val member: Member,
    balance: Long = 0,
) {
    // 외부에서 balance를 직접 바꾸지 못하게 막고, deposit/withdraw로만 바뀌게 한다
    var balance: Long = balance
        protected set

    fun deposit(amount: Long) {
        validateAmount(amount)
        balance += amount
    }

    fun withdraw(amount: Long) {
        validateAmount(amount)
        // 검사를 먼저 하고 통과할 때만 차감하므로, 예외가 나면 잔액은 그대로다
        if (amount > balance) throw InsufficientBalanceException(balance, amount)
        balance -= amount
    }

    private fun validateAmount(amount: Long) = require(amount > 0) { "금액은 0보다 커야 합니다." }
}
