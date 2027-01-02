package com.example.ledger.support

import org.springframework.jdbc.core.JdbcTemplate

/**
 * 커밋하는 테스트의 정리 코드에서 거래 기록을 모두 지운다.
 *
 * trg_transactions_block_delete가 delete를 거절하므로, 트리거가 실행되지 않는 truncate를 쓴다.
 * truncate는 실행 중인 트랜잭션을 암묵적으로 커밋하므로 @Transactional 테스트에서는 쓰지 않는다.
 */
fun JdbcTemplate.deleteAllTransactions() = execute("truncate table transactions")
