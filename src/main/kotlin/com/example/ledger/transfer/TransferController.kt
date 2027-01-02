package com.example.ledger.transfer

import com.example.ledger.account.TransactionResponse
import com.example.ledger.common.AMOUNT_LIMIT_MESSAGE
import com.example.ledger.common.EXAMPLE_ACCOUNT_NOT_FOUND
import com.example.ledger.common.EXAMPLE_IDEMPOTENCY_KEY_CONFLICT
import com.example.ledger.common.EXAMPLE_INSUFFICIENT_BALANCE
import com.example.ledger.common.EXAMPLE_TRANSFER
import com.example.ledger.common.ErrorResponse
import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
import com.example.ledger.common.MAX_AMOUNT_PER_TRANSACTION
import com.example.ledger.common.MEMBER_ID_HEADER
import com.example.ledger.common.MIN_AMOUNT_PER_TRANSACTION
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/transfers")
class TransferController(
    private val transferService: TransferService,
) {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "transfer", summary = "계좌 간 이체")
    @ApiResponse(
        responseCode = "201",
        description = "이체 성공",
        content = [
            Content(
                schema = Schema(implementation = TransferResponse::class),
                examples = [
                    ExampleObject(name = "이체 성공", value = EXAMPLE_TRANSFER),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "404",
        description = "출금 계좌가 없거나 본인 계좌가 아님, 또는 입금 계좌를 찾을 수 없음",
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
    fun transfer(
        // 헤더가 없으면 MissingRequestHeaderException이 나고 GlobalExceptionHandler가 400으로 응답한다
        @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @RequestHeader(IDEMPOTENCY_KEY_HEADER) idempotencyKey: String,
        @Valid @RequestBody request: TransferRequest,
    ): TransferResponse {
        val result =
            transferService.transfer(
                memberId = memberId,
                fromAccountId = request.fromAccountId,
                toAccountId = request.toAccountId,
                amount = request.amount,
                idempotencyKey = idempotencyKey,
            )
        return TransferResponse(
            transferOut = TransactionResponse.from(result.transferOut),
            transferIn = TransactionResponse.from(result.transferIn),
        )
    }
}

data class TransferRequest(
    val fromAccountId: Long,
    val toAccountId: Long,
    @field:Min(MIN_AMOUNT_PER_TRANSACTION, message = AMOUNT_LIMIT_MESSAGE)
    @field:Max(MAX_AMOUNT_PER_TRANSACTION, message = AMOUNT_LIMIT_MESSAGE)
    val amount: Long,
)

data class TransferResponse(
    val transferOut: TransactionResponse,
    val transferIn: TransactionResponse,
)
