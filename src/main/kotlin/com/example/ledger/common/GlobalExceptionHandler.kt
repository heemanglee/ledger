package com.example.ledger.common

import org.hibernate.exception.ConstraintViolationException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

private const val IDEMPOTENCY_KEY_UNIQUE_CONSTRAINT = "uk_transactions_account_idempotency_key"

data class ErrorResponse(
    val status: Int,
    val message: String?,
)

@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleBadRequest(e: IllegalArgumentException) = error(HttpStatus.BAD_REQUEST, e.message)

    // 요청 파라미터(RequestParam)를 지정한 타입으로 변환하지 못했을 때
    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun handleTypeMismatch(e: MethodArgumentTypeMismatchException) =
        error(HttpStatus.BAD_REQUEST, "잘못된 요청 값입니다. (${e.name}: ${e.value})")

    // @Valid를 붙인 요청 본문(RequestBody)이 검증에 실패했을 때
    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(e: MethodArgumentNotValidException) =
        error(
            HttpStatus.BAD_REQUEST,
            e.bindingResult.fieldErrors
                .sortedWith(compareBy({ it.field }, { it.defaultMessage }))
                .joinToString(" ") { it.defaultMessage.orEmpty() },
        )

    // 필수 헤더(Idempotency-Key 등)가 없을 때
    @ExceptionHandler(MissingRequestHeaderException::class)
    fun handleMissingHeader(e: MissingRequestHeaderException) =
        error(HttpStatus.BAD_REQUEST, "${e.headerName} 헤더가 필요합니다.")

    // 요청 대상 계좌가 외부 API로 다룰 수 없는 SYSTEM 계좌이므로 잘못된 요청으로 보고 400
    @ExceptionHandler(SystemAccountNotAllowedException::class)
    fun handleSystemAccount(e: SystemAccountNotAllowedException) = error(HttpStatus.BAD_REQUEST, e.message)

    @ExceptionHandler(AccountNotFoundException::class)
    fun handleNotFound(e: AccountNotFoundException) = error(HttpStatus.NOT_FOUND, e.message)

    @ExceptionHandler(MemberNotFoundException::class)
    fun handleMemberNotFound(e: MemberNotFoundException) = error(HttpStatus.NOT_FOUND, e.message)

    // 이미 가입된 이메일과 충돌하므로 409. 동시 요청에서 DB unique 제약에 걸린 경우도 서비스가 이 예외로 바꿔 던진다.
    @ExceptionHandler(DuplicateEmailException::class)
    fun handleDuplicateEmail(e: DuplicateEmailException) = error(HttpStatus.CONFLICT, e.message)

    // 요청 형식은 맞지만 현재 잔액 상태와 충돌하므로 409
    @ExceptionHandler(InsufficientBalanceException::class)
    fun handleInsufficient(e: InsufficientBalanceException) = error(HttpStatus.CONFLICT, e.message)

    // 같은 멱등성 키로 내용이 다른 이체, 입금, 출금이 들어오면 이미 처리된 요청과 충돌하므로 409
    @ExceptionHandler(IdempotencyKeyConflictException::class)
    fun handleIdempotencyConflict(e: IdempotencyKeyConflictException) = error(HttpStatus.CONFLICT, e.message)

    @ExceptionHandler(DataIntegrityViolationException::class)
    fun handleDataIntegrityViolation(e: DataIntegrityViolationException): ResponseEntity<ErrorResponse> {
        if (isIdempotencyKeyUniqueViolation(e)) {
            return error(HttpStatus.CONFLICT, "같은 Idempotency-Key로 동시에 처리된 요청이 있습니다. 같은 키로 다시 요청하면 처리된 결과를 돌려받습니다.")
        }
        log.error("예상하지 못한 데이터 무결성 위반", e)
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.")
    }

    // Hibernate가 제약 이름을 뽑아내지 못하면 null이므로 DB 오류 메시지에서 제약 이름을 찾는다.
    private fun isIdempotencyKeyUniqueViolation(e: DataIntegrityViolationException): Boolean {
        val constraintName = (e.cause as? ConstraintViolationException)?.constraintName
        val text = constraintName ?: e.mostSpecificCause.message.orEmpty()
        return text.contains(IDEMPOTENCY_KEY_UNIQUE_CONSTRAINT, ignoreCase = true)
    }

    private fun error(
        status: HttpStatus,
        message: String?,
    ) = ResponseEntity.status(status).body(ErrorResponse(status.value(), message))
}
