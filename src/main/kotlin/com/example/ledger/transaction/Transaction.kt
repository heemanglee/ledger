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

@Entity
@Table(name = "transactions")
class Transaction(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
    val accountId: Long,
    @Enumerated(EnumType.STRING)
    // Hibernate 6은 H2와 MySQL에서 EnumType.STRING을 네이티브 enum 컬럼으로 매핑한다.
    // enum 컬럼을 사용하게 되면 enum에 상수를 추가할 때마다 테이블 업데이트가 필요하다.
    // 현재는 구현 단계이므로 enum 상수가 자주 바뀔 수 있어 varchar 타입으로 생성한다.
    @JdbcTypeCode(SqlTypes.VARCHAR)
    val type: TransactionType,
    val amount: Long,
    val balanceAfter: Long, // 거래 직후 잔액. 나중에 잔액 흐름을 추적할 때 쓴다
    val createdAt: Instant = Instant.now(),
)
