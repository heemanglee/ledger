package com.example.ledger.member

import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.temporal.ChronoUnit

@Entity
@Table(name = "members")
class Member(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
    val name: String,
    val email: String,
    val emailVerified: Boolean,
    // DB 컬럼(datetime(6))이 마이크로초까지만 저장하므로 생성 시점에 맞춰 자른다.
    val createdAt: Instant = Instant.now().truncatedTo(ChronoUnit.MICROS),
)
