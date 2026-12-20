package com.example.ledger.support

import com.example.ledger.account.Account
import com.example.ledger.account.AccountRepository
import com.example.ledger.account.AccountType

/**
 * 커밋하는 테스트의 정리 코드에서 accounts를 통째로 지우면 Flyway V5가 심은 SYSTEM 계좌까지 사라진다.
 * SYSTEM 계좌는 마이그레이션으로만 만들 수 있어 다시 심을 경로가 없으므로, USER 계좌만 골라 지운다.
 */
fun AccountRepository.deleteAllUserAccounts() = deleteAllInBatch(findByTypeOrderByIdAsc(AccountType.USER))

/** Flyway V5가 심은 SYSTEM 계좌. 정확히 1개여야 한다. */
fun AccountRepository.systemAccount(): Account = findByTypeOrderByIdAsc(AccountType.SYSTEM).single()
