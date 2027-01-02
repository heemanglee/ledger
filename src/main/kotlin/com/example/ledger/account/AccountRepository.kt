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

    // 엔티티가 아니라 id만 읽으므로 영속성 컨텍스트에 Account가 올라가지 않는다.
    // 엔티티를 먼저 읽어 두면, 같은 트랜잭션의 findByIdForUpdate가 DB에서 최신 행을 읽어도
    // Hibernate는 이미 관리 중인 엔티티의 필드를 덮어쓰지 않아 오래된 balance로 계산하게 된다.
    @Query("select a.id from Account a where a.type = :type order by a.id asc")
    fun findIdsByType(type: AccountType): List<Long>

    // findIdsByType과 같은 이유로 엔티티를 읽지 않는다. 락을 잡기 전에 소유주를 검증할 때 쓴다.
    // a.member.id는 accounts.member_id를 그대로 읽으므로 members를 조인하지 않는다.
    @Query("select new com.example.ledger.account.AccountOwner(a.type, a.member.id) from Account a where a.id = :id")
    fun findOwnerById(id: Long): AccountOwner?
}
