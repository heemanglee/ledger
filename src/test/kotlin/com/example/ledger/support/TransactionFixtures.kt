package com.example.ledger.support

import org.springframework.jdbc.core.JdbcTemplate

/**
 * 커밋하는 테스트의 정리 코드에서 거래 기록을 모두 지운다.
 *
 * InnoDB는 delete가 행을 지울 때마다 FK를 검사한다. `delete from transactions`는 id가 작은 행부터 지우므로,
 * 짝의 두 번째 기록이 아직 참조하는 첫 번째 기록에서 fk_transactions_counterpart(restrict)에 걸린다.
 * counterpart_id는 항상 먼저 저장된(id가 작은) 기록을 가리키므로 id 내림차순으로 지우면 참조하는 쪽이 먼저 지워진다.
 */
fun JdbcTemplate.deleteAllTransactions() = update("delete from transactions order by id desc")
