package com.example.ledger.account

import com.example.ledger.common.InsufficientBalanceException
import com.example.ledger.member.MemberRepository
import com.example.ledger.support.saveOwner
import com.example.ledger.support.systemAccount
import jakarta.persistence.EntityManager
import org.hibernate.Hibernate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Flyway V5가 심은 SYSTEM 계좌와 계좌 유형 매핑을 실제 MySQL에서 확인한다.
// 잔액을 바꾸는 테스트가 있으므로 @Transactional 롤백으로 SYSTEM 계좌 잔액을 원래대로 되돌린다.
@SpringBootTest
@Transactional
class SystemAccountTest {
    @Autowired lateinit var accountRepository: AccountRepository

    @Autowired lateinit var accountService: AccountService

    @Autowired lateinit var memberRepository: MemberRepository

    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @Autowired lateinit var entityManager: EntityManager

    private fun count(sql: String) = jdbcTemplate.queryForObject(sql, Long::class.java)

    @Test
    fun `마이그레이션 후 SYSTEM 계좌는 정확히 1개이고 소유 회원이 없으며 잔액은 0이다`() {
        // 엔티티 매핑을 거치지 않고 DB 값을 직접 확인한다
        assertEquals(1, count("select count(*) from accounts where type = 'SYSTEM'"))
        assertEquals(
            1,
            count("select count(*) from accounts where type = 'SYSTEM' and member_id is null and balance = 0"),
        )

        val systems = accountRepository.findByTypeOrderByIdAsc(AccountType.SYSTEM)
        assertEquals(1, systems.size)
        assertNull(systems.single().member)
        assertEquals(0, systems.single().balance)
    }

    @Test
    fun `서비스로 만든 계좌는 USER이고 소유 회원이 있으며, DB에 소유 회원 없는 USER 계좌는 없다`() {
        val memberId = memberRepository.saveOwner()
        val account = accountService.create(memberId)

        assertEquals(AccountType.USER, account.type)
        assertEquals(memberId, account.member?.id)
        assertEquals(0, count("select count(*) from accounts where type = 'USER' and member_id is null"))
        assertEquals(0, count("select count(*) from accounts where type not in ('USER', 'SYSTEM')"))
    }

    @Test
    fun `영속성 컨텍스트를 비우고 다시 조회한 SYSTEM 계좌는 type이 SYSTEM이고 member는 null이다`() {
        val systemId = accountRepository.systemAccount().id!!
        // 1차 캐시에 남은 객체가 아니라 DB에서 새로 로딩한 객체를 확인해야 하므로 영속성 컨텍스트를 비운다
        entityManager.clear()

        // Hibernate는 인자 없는 생성자로 객체를 만들고 DB 값으로 필드를 채운다.
        // init의 회원 필수 검사와 type 기본값(USER)은 실행되지 않는다.
        val reloaded = accountRepository.findById(systemId).get()
        assertEquals(AccountType.SYSTEM, reloaded.type)
        assertTrue(reloaded.isSystem)
        assertNull(reloaded.member)
    }

    @Test
    fun `USER 계좌의 소유 회원 id를 읽어도 회원을 조회하지 않는다`() {
        val memberId = memberRepository.saveOwner()
        val accountId = accountService.create(memberId).id!!
        // 저장할 때 넣은 Member 객체가 아니라 DB에서 로딩할 때 만들어지는 프록시를 확인해야 하므로 영속성 컨텍스트를 비운다
        entityManager.flush()
        entityManager.clear()

        val reloaded = accountRepository.findById(accountId).get()

        // 프록시는 accounts.member_id를 id로 가지고 있어서, id만 읽으면 초기화(members 조회)되지 않는다
        assertEquals(memberId, reloaded.member?.id)
        assertFalse(Hibernate.isInitialized(reloaded.member))
    }

    @Test
    fun `SYSTEM 계좌는 도메인 출금에서 음수 잔액을 허용한다`() {
        val system = accountRepository.systemAccount()

        system.withdraw(5_000)
        assertEquals(-5_000, system.balance)

        // DB에도 음수 잔액이 저장되는지 확인한다. 테스트가 끝나면 롤백되어 잔액은 0으로 돌아간다.
        entityManager.flush()
        entityManager.clear()
        assertEquals(-5_000, accountRepository.findById(system.id!!).get().balance)
    }

    @Test
    fun `SYSTEM 계좌의 잔액이 Long 범위를 벗어나면 ArithmeticException이 나고 잔액은 그대로다`() {
        val system = accountRepository.systemAccount()

        system.withdraw(Long.MAX_VALUE)
        system.withdraw(1)
        assertEquals(Long.MIN_VALUE, system.balance)
        assertFailsWith<ArithmeticException> { system.withdraw(1) }
        assertEquals(Long.MIN_VALUE, system.balance)

        // Long.MIN_VALUE + Long.MAX_VALUE + Long.MAX_VALUE = Long.MAX_VALUE - 1
        system.deposit(Long.MAX_VALUE)
        system.deposit(Long.MAX_VALUE)
        assertFailsWith<ArithmeticException> { system.deposit(2) }
        assertEquals(Long.MAX_VALUE - 1, system.balance)
    }

    @Test
    fun `USER 계좌는 잔액보다 많이 출금하면 예외가 나고 잔액은 그대로다`() {
        val account = accountService.create(memberRepository.saveOwner())
        account.deposit(1_000)

        assertFailsWith<InsufficientBalanceException> { account.withdraw(1_001) }
        assertEquals(1_000, account.balance)
        assertNotNull(account.member)
    }
}
