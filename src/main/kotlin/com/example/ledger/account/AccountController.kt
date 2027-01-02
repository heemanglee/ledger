package com.example.ledger.account

import com.example.ledger.common.AMOUNT_LIMIT_MESSAGE
import com.example.ledger.common.EXAMPLE_ACCOUNT
import com.example.ledger.common.EXAMPLE_ACCOUNT_CREATED
import com.example.ledger.common.EXAMPLE_ACCOUNT_NOT_FOUND
import com.example.ledger.common.EXAMPLE_ACCOUNT_TRANSACTIONS
import com.example.ledger.common.EXAMPLE_BALANCE_OUT_OF_RANGE
import com.example.ledger.common.EXAMPLE_DEPOSIT
import com.example.ledger.common.EXAMPLE_IDEMPOTENCY_KEY_CONFLICT
import com.example.ledger.common.EXAMPLE_INSUFFICIENT_BALANCE
import com.example.ledger.common.EXAMPLE_MEMBER_NOT_FOUND
import com.example.ledger.common.EXAMPLE_WITHDRAW
import com.example.ledger.common.ErrorResponse
import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
import com.example.ledger.common.MAX_AMOUNT_PER_TRANSACTION
import com.example.ledger.common.MEMBER_ID_HEADER
import com.example.ledger.common.MIN_AMOUNT_PER_TRANSACTION
import com.example.ledger.transaction.Transaction
import com.example.ledger.transaction.TransactionType
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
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
    @Operation(operationId = "createAccount", summary = "회원의 계좌 개설")
    @ApiResponse(
        responseCode = "201",
        description = "계좌 개설 성공",
        content = [
            Content(
                schema = Schema(implementation = AccountResponse::class),
                examples = [
                    ExampleObject(name = "계좌 개설 성공", value = EXAMPLE_ACCOUNT_CREATED),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "404",
        description = "회원을 찾을 수 없음",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "회원 없음", value = EXAMPLE_MEMBER_NOT_FOUND),
                ],
            ),
        ],
    )
    fun create(
        @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
    ): AccountResponse = AccountResponse.from(accountService.create(memberId))

    @GetMapping("/{id}")
    @ResponseStatus(HttpStatus.OK)
    @Operation(operationId = "getAccount", summary = "계좌 조회")
    @ApiResponse(
        responseCode = "200",
        description = "계좌 조회 성공",
        content = [
            Content(
                schema = Schema(implementation = AccountResponse::class),
                examples = [
                    ExampleObject(name = "계좌 조회 성공", value = EXAMPLE_ACCOUNT),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "404",
        description = "계좌가 없거나 본인 계좌가 아님",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "계좌 없음", value = EXAMPLE_ACCOUNT_NOT_FOUND),
                ],
            ),
        ],
    )
    fun get(
        @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @PathVariable id: Long,
    ): AccountResponse = AccountResponse.from(accountService.getAccount(memberId = memberId, accountId = id))

    @GetMapping("/{id}/transactions")
    @ResponseStatus(HttpStatus.OK)
    @Operation(operationId = "getAccountTransactions", summary = "계좌의 거래 내역을 최신순으로 조회")
    @ApiResponse(
        responseCode = "200",
        description = "거래 내역 조회 성공",
        content = [
            Content(
                array = ArraySchema(schema = Schema(implementation = TransactionResponse::class)),
                examples = [
                    ExampleObject(name = "거래 내역 조회 성공", value = EXAMPLE_ACCOUNT_TRANSACTIONS),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "404",
        description = "계좌가 없거나 본인 계좌가 아님",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "계좌 없음", value = EXAMPLE_ACCOUNT_NOT_FOUND),
                ],
            ),
        ],
    )
    fun transactions(
        @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @PathVariable id: Long,
        @RequestParam(required = false) type: TransactionType?,
    ): List<TransactionResponse> =
        accountService
            .getTransactions(memberId = memberId, accountId = id, type = type)
            .map { TransactionResponse.from(it) }

    @PostMapping("/{id}/deposit")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "deposit", summary = "계좌에 입금")
    @ApiResponse(
        responseCode = "201",
        description = "입금 성공",
        content = [
            Content(
                schema = Schema(implementation = TransactionResponse::class),
                examples = [
                    ExampleObject(name = "입금 성공", value = EXAMPLE_DEPOSIT),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "404",
        description = "계좌가 없거나 본인 계좌가 아님",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "계좌 없음", value = EXAMPLE_ACCOUNT_NOT_FOUND),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "409",
        description = "잔액 범위 초과 또는 Idempotency-Key 충돌",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "잔액 범위 초과", value = EXAMPLE_BALANCE_OUT_OF_RANGE),
                    ExampleObject(name = "멱등키 충돌", value = EXAMPLE_IDEMPOTENCY_KEY_CONFLICT),
                ],
            ),
        ],
    )
    fun deposit(
        @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @PathVariable id: Long,
        @RequestHeader(IDEMPOTENCY_KEY_HEADER) idempotencyKey: String,
        @RequestBody request: DepositRequest,
    ): TransactionResponse =
        TransactionResponse.from(
            accountService.deposit(
                memberId = memberId,
                accountId = id,
                amount = request.amount,
                idempotencyKey = idempotencyKey,
            ),
        )

    @PostMapping("/{id}/withdraw")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "withdraw", summary = "계좌에서 출금")
    @ApiResponse(
        responseCode = "201",
        description = "출금 성공",
        content = [
            Content(
                schema = Schema(implementation = TransactionResponse::class),
                examples = [
                    ExampleObject(name = "출금 성공", value = EXAMPLE_WITHDRAW),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "404",
        description = "계좌가 없거나 본인 계좌가 아님",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "계좌 없음", value = EXAMPLE_ACCOUNT_NOT_FOUND),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "409",
        description = "잔액 부족 또는 Idempotency-Key 충돌",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "잔액 부족", value = EXAMPLE_INSUFFICIENT_BALANCE),
                    ExampleObject(name = "멱등키 충돌", value = EXAMPLE_IDEMPOTENCY_KEY_CONFLICT),
                ],
            ),
        ],
    )
    fun withdraw(
        @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @PathVariable id: Long,
        @RequestHeader(IDEMPOTENCY_KEY_HEADER) idempotencyKey: String,
        @Valid @RequestBody request: WithdrawRequest,
    ): TransactionResponse =
        TransactionResponse.from(
            accountService.withdraw(
                memberId = memberId,
                accountId = id,
                amount = request.amount,
                idempotencyKey = idempotencyKey,
            ),
        )
}

data class DepositRequest(
    val amount: Long,
)

data class WithdrawRequest(
    @field:Min(MIN_AMOUNT_PER_TRANSACTION, message = AMOUNT_LIMIT_MESSAGE)
    @field:Max(MAX_AMOUNT_PER_TRANSACTION, message = AMOUNT_LIMIT_MESSAGE)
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
