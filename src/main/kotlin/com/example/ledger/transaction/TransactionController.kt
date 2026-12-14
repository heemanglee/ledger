package com.example.ledger.transaction

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.*
import java.time.Instant

@RestController
@RequestMapping("/transactions")
class TransactionController(
    private val transactionService: TransactionService,
) {
    @PostMapping("/deposit")
    @ResponseStatus(HttpStatus.CREATED)
    fun deposit(@RequestBody request: DepositRequest): TransactionResponse =
        TransactionResponse.from(transactionService.deposit(request.amount))

    @ExceptionHandler(IllegalArgumentException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleBadRequest(e: IllegalArgumentException): Map<String, String?> =
        mapOf("message" to e.message)
}

data class DepositRequest(val amount: Long)

data class TransactionResponse(
    val id: Long,
    val type: TransactionType,
    val amount: Long,
    val createdAt: Instant,
) {
    companion object {
        fun from(transaction: Transaction) = TransactionResponse(
            id = transaction.id!!,
            type = transaction.type,
            amount = transaction.amount,
            createdAt = transaction.createdAt,
        )
    }
}
