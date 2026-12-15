package com.example.ledger.transaction

import org.springframework.data.jpa.repository.JpaRepository

interface TransactionRepository : JpaRepository<Transaction, Long> {
    fun findByAccountIdOrderByCreatedAtDescIdDesc(accountId: Long): List<Transaction>
}
