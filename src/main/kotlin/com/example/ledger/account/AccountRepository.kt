package com.example.ledger.account

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface AccountRepository : JpaRepository<Account, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    fun findByIdForUpdate(id: Long): Account?

    @Query("select a from Account a where a.member.id = :memberId order by a.id asc")
    fun findByMemberIdOrderByIdAsc(memberId: Long): List<Account>
}
