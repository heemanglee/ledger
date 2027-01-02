package com.example.ledger.account

import com.example.ledger.common.AMOUNT_LIMIT_RULE
import com.example.ledger.common.BalanceOutOfRangeException
import com.example.ledger.common.InsufficientBalanceException
import com.example.ledger.common.MAX_AMOUNT_PER_TRANSACTION
import com.example.ledger.member.Member
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

/**
 * 주생성자는 USER 계좌 개설 전용이다. SYSTEM 계좌는 Flyway V5가 심은 레코드를 DB에서 로딩할 때만 존재한다.
 *
 * Hibernate는 Kotlin JPA 플러그인이 만든 인자 없는 생성자로 객체를 만든 뒤 DB 값으로 필드를 채운다.
 * 이 생성자는 프로퍼티 초기값과 init 블록을 실행하지 않으므로, 로딩할 때는 init의 회원 필수 검사와
 * type 기본값(USER)이 적용되지 않고 DB에 저장된 type과 member_id가 그대로 들어온다.
 */
@Entity
@Table(name = "accounts")
class Account(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    val member: Member?,
    balance: Long = 0,
) {
    // 외부에서 balance를 직접 바꾸지 못하게 막고, deposit/withdraw로만 바뀌게 한다
    var balance: Long = balance
        protected set

    // SYSTEM 계좌 말곤 전부다 USER 타입이어야 한다.
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    val type: AccountType = AccountType.USER

    init {
        require(member != null) { "USER 계좌는 소유 회원이 필요합니다." }
    }

    val isSystem: Boolean
        get() = type == AccountType.SYSTEM

    fun deposit(amount: Long) {
        validateAmount(amount)
        balance =
            try {
                Math.addExact(balance, amount)
            } catch (e: ArithmeticException) {
                // SYSTEM 계좌의 잔액은 클라이언트가 해결할 수 없으므로 그대로 던져 500으로 응답한다.
                if (isSystem) throw e
                throw BalanceOutOfRangeException()
            }
    }

    fun withdraw(amount: Long) {
        validateAmount(amount)
        // 1회 한도는 USER 계좌의 출금과 이체에만 적용한다.
        // 입금도 SYSTEM 계좌의 withdraw를 호출하므로, 모든 계좌에 적용하면 입금까지 제한된다.
        if (type == AccountType.USER) validateAmountLimit(amount)
        // SYSTEM 계좌는 음수 잔액을 허용하므로 잔액 부족 검사는 USER 계좌에만 적용한다.
        // 검사를 먼저 하고 통과할 때만 차감하므로, 예외가 나면 잔액은 그대로다
        if (type == AccountType.USER && amount > balance) throw InsufficientBalanceException(balance, amount)
        // USER 계좌는 위에서 잔액을 검사했으므로, Long 범위를 벗어나는 예외(ArithmeticException)는 SYSTEM 계좌에서만 발생한다.
        balance = Math.subtractExact(balance, amount)
    }

    private fun validateAmount(amount: Long) = require(amount > 0) { "금액은 0보다 커야 합니다." }

    private fun validateAmountLimit(amount: Long) =
        require(amount <= MAX_AMOUNT_PER_TRANSACTION) { "$AMOUNT_LIMIT_RULE (요청: $amount)" }
}
