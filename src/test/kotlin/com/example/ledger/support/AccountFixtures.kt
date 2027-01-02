package com.example.ledger.support

import com.example.ledger.account.Account
import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountType
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID

/**
 * 커밋하는 테스트의 정리 코드에서 accounts를 통째로 지우면 Flyway V5가 심은 SYSTEM 계좌까지 사라진다.
 * SYSTEM 계좌는 마이그레이션으로만 만들 수 있어 다시 심을 경로가 없으므로, USER 계좌만 골라 지운다.
 */
fun AccountRepository.deleteAllUserAccounts() = deleteAllInBatch(findByTypeOrderByIdAsc(AccountType.USER))

/** Flyway V5가 심은 SYSTEM 계좌. 정확히 1개여야 한다. */
fun AccountRepository.systemAccount(): Account = findByTypeOrderByIdAsc(AccountType.SYSTEM).single()

/**
 * 계좌 소유주로 요청할 때 X-Member-Id로 보낼 회원 id.
 * 없는 계좌나 SYSTEM 계좌는 소유 회원이 없으므로, 어떤 회원의 id도 아닌 0을 돌려준다.
 */
fun AccountRepository.ownerIdOf(accountId: Long): Long = findOwnerById(accountId)?.memberId ?: 0

/**
 * 입금과 출금은 SYSTEM 계좌 잔액도 바꾼다. 커밋하는 테스트의 정리 코드는 USER 계좌만 지우므로,
 * 바뀐 SYSTEM 잔액이 다음 테스트로 넘어가지 않게 V5가 심은 값(0)으로 되돌린다.
 */
fun JdbcTemplate.resetSystemAccountBalance() = update("update accounts set balance = 0 where type = 'SYSTEM'")

/** 입금, 출금, 이체 요청마다 다른 Idempotency-Key를 쓸 때 사용한다. */
fun newIdempotencyKey(): String = UUID.randomUUID().toString()
