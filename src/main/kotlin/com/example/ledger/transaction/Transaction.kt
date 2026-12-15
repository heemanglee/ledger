package com.example.ledger.transaction

import jakarta.persistence.*
import java.time.Instant

@Entity
@Table(name = "transactions")
class Transaction(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,

    val accountId: Long,

    @Enumerated(EnumType.STRING) // DB에 0/1 대신 "DEPOSIT" 문자열로 저장
    val type: TransactionType,

    val amount: Long,
    val balanceAfter: Long, // 거래 직후 잔액. 나중에 잔액 흐름을 추적할 때 쓴다
    val createdAt: Instant = Instant.now(),
)
