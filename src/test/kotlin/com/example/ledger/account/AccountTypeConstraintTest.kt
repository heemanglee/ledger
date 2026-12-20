package com.example.ledger.account

import com.example.ledger.member.MemberRepository
import com.example.ledger.support.saveOwner
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

// MySQL 오류 코드: Check constraint '%s' is violated.
private const val ER_CHECK_CONSTRAINT_VIOLATED = 3819

// 엔티티와 서비스 검사를 거치지 않고 SQL로 직접 넣어도, DB check 제약이 유형별 소유 회원 규칙을 강제하는지 확인한다.
//
// @Transactional을 붙이지 않는다. 제약 위반이 테스트 트랜잭션 안에서 나면 그 트랜잭션에 이어지는 검증이
// 실패한 트랜잭션 위에서 실행된다. 대신 JdbcTemplate을 트랜잭션 없이(auto-commit) 실행해 insert마다
// 독립된 트랜잭션으로 처리한다. 거절된 insert는 아무 행도 남기지 않는다.
@SpringBootTest
class AccountTypeConstraintTest {
    @Autowired lateinit var jdbcTemplate: JdbcTemplate

    @Autowired lateinit var memberRepository: MemberRepository

    private val createdMemberIds = mutableListOf<Long>()

    @AfterEach
    fun cleanUp() {
        // 이 테스트가 커밋한 회원만 지운다. 거절된 insert는 계좌를 남기지 않으므로 회원 FK에 걸리지 않는다.
        createdMemberIds.forEach { memberRepository.deleteById(it) }
    }

    private fun saveMember() = memberRepository.saveOwner().also { createdMemberIds += it }

    private fun accountCount() = jdbcTemplate.queryForObject("select count(*) from accounts", Long::class.java)

    private fun assertCheckViolation(
        vararg constraints: String,
        insert: () -> Unit,
    ) {
        val before = accountCount()
        // Spring의 JdbcTemplate 예외 변환은 MySQL check 제약 위반(3819, SQLState HY000)을 분류하지 못해
        // DataIntegrityViolationException이 아닌 UncategorizedSQLException으로 감싼다.
        // 그래서 예외 타입 대신 원인 SQLException의 MySQL 오류 코드와 제약 이름으로 확인한다.
        val e = assertFailsWith<DataAccessException> { insert() }
        val sqlException = assertIs<SQLException>(e.mostSpecificCause)
        assertEquals(ER_CHECK_CONSTRAINT_VIOLATED, sqlException.errorCode)
        // 다른 제약(FK 등)이 아니라 지정한 check 제약에 걸렸는지 확인한다
        val message = sqlException.message.orEmpty()
        assertTrue(
            constraints.any { message.contains("'$it'", ignoreCase = true) },
            "예상한 제약(${constraints.joinToString()})이 아닙니다: $message",
        )
        assertEquals(before, accountCount())
    }

    @Test
    fun `USER 계좌에 소유 회원이 없으면 check 제약에 걸린다`() {
        assertCheckViolation("ck_accounts_member_by_type") {
            jdbcTemplate.update("insert into accounts (balance, type, member_id) values (0, 'USER', null)")
        }
    }

    @Test
    fun `SYSTEM 계좌에 소유 회원이 있으면 check 제약에 걸린다`() {
        // 존재하는 회원을 넣어 FK가 아니라 check 제약 때문에 거절되는지 확인한다
        val memberId = saveMember()
        assertCheckViolation("ck_accounts_member_by_type") {
            jdbcTemplate.update("insert into accounts (balance, type, member_id) values (0, 'SYSTEM', ?)", memberId)
        }
    }

    @Test
    fun `USER와 SYSTEM이 아닌 type은 check 제약에 걸린다`() {
        val memberId = saveMember()
        // 유형 값이 틀리면 유형별 소유 회원 규칙(ck_accounts_member_by_type)도 함께 어긋난다.
        // 두 제약 중 어느 쪽 이름으로 보고할지는 MySQL이 정하므로 둘 다 허용한다.
        assertCheckViolation("ck_accounts_type", "ck_accounts_member_by_type") {
            jdbcTemplate.update("insert into accounts (balance, type, member_id) values (0, 'BANK', ?)", memberId)
        }
    }
}
