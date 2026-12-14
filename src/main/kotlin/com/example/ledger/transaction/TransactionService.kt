package com.example.ledger.transaction

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class TransactionService(
    private val transactionRepository: TransactionRepository, // 생성자 주입
) {
    @Transactional
    fun deposit(amount: Long): Transaction {
        require(amount > 0) { "입금 금액은 0보다 커야 합니다." }
        return transactionRepository.save(
            Transaction(type = TransactionType.DEPOSIT, amount = amount),
        )
    }
}
