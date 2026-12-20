package com.example.ledger.account

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface AccountRepository : JpaRepository<Account, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    fun findByIdForUpdate(id: Long): Account?

    // SYSTEM 계좌는 member_id가 null이므로 이 조건에 걸리지 않는다. 회원 계좌 목록에 섞이지 않는다.
    @Query("select a from Account a where a.member.id = :memberId order by a.id asc")
    fun findByMemberIdOrderByIdAsc(memberId: Long): List<Account>

    // SYSTEM 계좌가 정확히 1개인지 확인할 때 쓴다.
    fun findByTypeOrderByIdAsc(type: AccountType): List<Account>
}
