package com.example.ledger.transaction

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant
import java.time.temporal.ChronoUnit

@Entity
@Table(name = "transactions")
class Transaction(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
    val accountId: Long,
    @Enumerated(EnumType.STRING)
    // Hibernate 6은 MySQL과 H2(테스트)에서 EnumType.STRING을 네이티브 enum 컬럼으로 매핑한다.
    // enum 컬럼을 사용하게 되면 enum에 상수를 추가할 때마다 테이블 업데이트가 필요하다.
    // 현재는 구현 단계이므로 enum 상수가 자주 바뀔 수 있어 varchar 타입으로 생성한다.
    @JdbcTypeCode(SqlTypes.VARCHAR)
    val type: TransactionType,
    val amount: Long,
    val balanceAfter: Long, // 거래 직후 잔액. 나중에 잔액 흐름을 추적할 때 쓴다
    // DB 컬럼(timestamp(6))이 마이크로초까지만 저장하므로 생성 시점에 맞춰 자른다.
    // 자르지 않으면 처음 응답(나노초)과 저장된 레코드로 재현한 멱등 응답(마이크로초)의 값이 달라진다.
    val createdAt: Instant = Instant.now().truncatedTo(ChronoUnit.MICROS),
    // 이체 멱등성 키. TRANSFER_OUT 레코드에만 저장한다.
    val idempotencyKey: String? = null,
    // TRANSFER_IN 레코드에만 짝이 되는 TRANSFER_OUT의 id를 저장한다.
    val transferOutId: Long? = null,
)
