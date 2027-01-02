package com.example.ledger.account

import com.example.ledger.common.AccountNotFoundException
import com.example.ledger.common.SystemAccountNotAllowedException

/** 계좌의 소유주를 검증할 때 필요한 값만 담는다. 계좌의 유형과 소유주는 바뀌지 않으므로 락 없이 읽어도 된다. */
data class AccountOwner(
    val type: AccountType,
    // SYSTEM 계좌는 소유 회원이 없으므로 null이다.
    val memberId: Long?,
)

/**
 * 조회, 입금, 출금, 이체할 계좌가 [memberId] 회원의 USER 계좌인지 검증한다.
 *
 * 입금, 출금, 이체는 이미 처리된 Idempotency-Key면 계좌를 읽지 않고 처음 기록을 반환하므로, 키를 조회하기 전에 호출해야 한다.
 * 나중에 호출하면 다른 회원이 계좌 id와 키로 남의 거래 기록을 받을 수 있다.
 *
 * @throws AccountNotFoundException 계좌가 없거나 소유주가 아닐 때. 계좌가 존재하는지 드러내지 않으려고 구분하지 않는다.
 * @throws SystemAccountNotAllowedException SYSTEM 계좌일 때
 */
fun AccountRepository.validateUserAccountOwner(
    accountId: Long,
    memberId: Long,
) {
    val owner = findOwnerById(accountId) ?: throw AccountNotFoundException(accountId)
    if (owner.type == AccountType.SYSTEM) throw SystemAccountNotAllowedException(accountId)
    if (owner.memberId != memberId) throw AccountNotFoundException(accountId)
}
