package com.example.ledger.transaction

import org.springframework.data.jpa.repository.JpaRepository

interface TransactionRepository : JpaRepository<Transaction, Long> {
    fun findByAccountIdOrderByCreatedAtDescIdDesc(accountId: Long): List<Transaction>

    fun findByAccountIdAndTypeOrderByCreatedAtDescIdDesc(
        accountId: Long,
        type: TransactionType,
    ): List<Transaction>

    fun findByAccountIdAndIdempotencyKey(
        accountId: Long,
        idempotencyKey: String,
    ): Transaction?

    fun findByCounterpartId(counterpartId: Long): Transaction?
}
