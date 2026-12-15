package com.example.ledger.common

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

data class ErrorResponse(val status: Int, val message: String?)

@RestControllerAdvice
class GlobalExceptionHandler {
    @ExceptionHandler(IllegalArgumentException::class)
    fun handleBadRequest(e: IllegalArgumentException) = error(HttpStatus.BAD_REQUEST, e.message)

    @ExceptionHandler(AccountNotFoundException::class)
    fun handleNotFound(e: AccountNotFoundException) = error(HttpStatus.NOT_FOUND, e.message)

    // 요청 형식은 맞지만 현재 잔액 상태와 충돌하므로 409
    @ExceptionHandler(InsufficientBalanceException::class)
    fun handleInsufficient(e: InsufficientBalanceException) = error(HttpStatus.CONFLICT, e.message)

    private fun error(status: HttpStatus, message: String?) =
        ResponseEntity.status(status).body(ErrorResponse(status.value(), message))
}
