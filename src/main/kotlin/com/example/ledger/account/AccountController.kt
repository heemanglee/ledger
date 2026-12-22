package com.example.ledger.account

import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
import com.example.ledger.transaction.Transaction
import com.example.ledger.transaction.TransactionType
import jakarta.validation.Valid
import jakarta.validation.constraints.NotNull
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@RestController
@RequestMapping("/accounts")
class AccountController(
    private val accountService: AccountService,
) {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @Valid @RequestBody request: CreateAccountRequest,
    ): AccountResponse = AccountResponse.from(accountService.create(request.memberId!!))

    @GetMapping("/{id}")
    fun get(
        @PathVariable id: Long,
    ): AccountResponse = AccountResponse.from(accountService.getAccount(id))

    @GetMapping("/{id}/transactions")
    fun transactions(
        @PathVariable id: Long,
        @RequestParam(required = false) type: TransactionType?,
    ): List<TransactionResponse> = accountService.getTransactions(id, type).map { TransactionResponse.from(it) }

    @PostMapping("/{id}/deposit")
    @ResponseStatus(HttpStatus.CREATED)
    fun deposit(
        @PathVariable id: Long,
        @RequestHeader(IDEMPOTENCY_KEY_HEADER) idempotencyKey: String,
        @RequestBody request: AmountRequest,
    ): TransactionResponse = TransactionResponse.from(accountService.deposit(id, request.amount, idempotencyKey))

    @PostMapping("/{id}/withdraw")
    @ResponseStatus(HttpStatus.CREATED)
    fun withdraw(
        @PathVariable id: Long,
        @RequestHeader(IDEMPOTENCY_KEY_HEADER) idempotencyKey: String,
        @RequestBody request: AmountRequest,
    ): TransactionResponse = TransactionResponse.from(accountService.withdraw(id, request.amount, idempotencyKey))
}

data class CreateAccountRequest(
    @field:NotNull(message = "회원 id는 필수입니다.")
    val memberId: Long?,
)

data class AmountRequest(
    val amount: Long,
)

data class AccountResponse(
    val id: Long,
    val type: AccountType,
    // SYSTEM 계좌는 소유 회원이 없으므로 null이다.
    val memberId: Long?,
    val balance: Long,
) {
    companion object {
        fun from(account: Account) = AccountResponse(account.id!!, account.type, account.member?.id, account.balance)
    }
}

data class TransactionResponse(
    val id: Long,
    val accountId: Long,
    val type: TransactionType,
    val amount: Long,
    val balanceAfter: Long,
    val createdAt: Instant,
) {
    companion object {
        fun from(t: Transaction) =
            TransactionResponse(t.id!!, t.accountId, t.type, t.amount, t.balanceAfter, t.createdAt)
    }
}
