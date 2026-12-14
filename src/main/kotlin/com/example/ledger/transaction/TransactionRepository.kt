package com.example.ledger.transaction

import org.springframework.data.jpa.repository.JpaRepository

// 구현 클래스를 직접 만들지 않아도 Spring Data JPA가 save() 등을 만들어 준다
interface TransactionRepository : JpaRepository<Transaction, Long>
