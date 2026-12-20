package com.example.ledger.transfer

import com.example.ledger.account.TransactionResponse
import com.example.ledger.common.IDEMPOTENCY_KEY_HEADER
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
    fun transfer(
        // 헤더가 없으면 MissingRequestHeaderException이 나고 GlobalExceptionHandler가 400으로 응답한다
        @RequestHeader(IDEMPOTENCY_KEY_HEADER) idempotencyKey: String,
        @RequestBody request: TransferRequest,
    ): TransferResponse {
        val result =
            transferService.transfer(request.fromAccountId, request.toAccountId, request.amount, idempotencyKey)
        return TransferResponse(
            transferOut = TransactionResponse.from(result.transferOut),
            transferIn = TransactionResponse.from(result.transferIn),
        )
    }
}

data class TransferRequest(
    val fromAccountId: Long,
    val toAccountId: Long,
    val amount: Long,
)

data class TransferResponse(
    val transferOut: TransactionResponse,
    val transferIn: TransactionResponse,
)
