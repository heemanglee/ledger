package com.example.ledger.common

import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import org.hibernate.exception.ConstraintViolationException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

private const val IDEMPOTENCY_KEY_UNIQUE_CONSTRAINT = "uk_transactions_account_idempotency_key"

data class ErrorResponse(
    val status: Int,
    val message: String?,
)

/**
 * 응답 상태 코드는 각 메서드가 반환하는 ResponseEntity가 정한다.
 * 400 메서드의 @ResponseStatus는 springdoc이 읽어 모든 API의 스펙에 400을 추가하는 용도다.
 * 404와 409는 일부 API에서만 발생하므로 여기에 붙이지 않고, 해당 컨트롤러 메서드에 @ApiResponse로 적는다.
 */
@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(IllegalArgumentException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ApiResponse(
        responseCode = "400",
        description = "잘못된 요청",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "경로나 쿼리 값의 타입이 잘못됨", value = EXAMPLE_TYPE_MISMATCH),
                    ExampleObject(name = "요청 본문이 잘못됨", value = EXAMPLE_NOT_READABLE),
                    ExampleObject(name = "출금이나 이체 금액이 범위를 벗어남", value = EXAMPLE_AMOUNT_OUT_OF_RANGE),
                ],
            ),
        ],
    )
    fun handleBadRequest(e: IllegalArgumentException) = error(HttpStatus.BAD_REQUEST, e.message)

    // 요청 파라미터(RequestParam)를 지정한 타입으로 변환하지 못했을 때
    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleTypeMismatch(e: MethodArgumentTypeMismatchException) =
        error(HttpStatus.BAD_REQUEST, "잘못된 요청 값입니다. (${e.name}: ${e.value})")

    // 요청 본문이 올바른 JSON이 아니거나 필드 타입이 맞지 않아 DTO로 변환하지 못했을 때
    @ExceptionHandler(HttpMessageNotReadableException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleNotReadable(e: HttpMessageNotReadableException) =
        error(HttpStatus.BAD_REQUEST, "요청 본문을 읽을 수 없습니다. JSON 형식과 필드 타입을 확인해 주세요.")

    // @Valid를 붙인 요청 본문(RequestBody)이 검증에 실패했을 때
    @ExceptionHandler(MethodArgumentNotValidException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleValidation(e: MethodArgumentNotValidException) =
        error(
            HttpStatus.BAD_REQUEST,
            e.bindingResult.fieldErrors
                .sortedWith(compareBy({ it.field }, { it.defaultMessage }))
                .joinToString(" ") { it.defaultMessage.orEmpty() },
        )

    // 필수 헤더(Idempotency-Key 등)가 없을 때
    @ExceptionHandler(MissingRequestHeaderException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleMissingHeader(e: MissingRequestHeaderException) =
        error(HttpStatus.BAD_REQUEST, "${e.headerName} 헤더가 필요합니다.")

    // 응답으로 SYSTEM 계좌의 id가 드러나지 않도록, 없는 계좌와 같은 상태 코드와 메시지로 응답하고 원인은 로그에만 남긴다.
    @ExceptionHandler(SystemAccountNotAllowedException::class)
    fun handleSystemAccount(e: SystemAccountNotAllowedException): ResponseEntity<ErrorResponse> {
        log.warn(e.message)
        return handleNotFound(AccountNotFoundException(e.accountId))
    }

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

    // 잔액 부족처럼 요청 형식은 맞지만 현재 잔액 상태와 충돌하므로 409
    @ExceptionHandler(BalanceOutOfRangeException::class)
    fun handleBalanceOutOfRange(e: BalanceOutOfRangeException) = error(HttpStatus.CONFLICT, e.message)

    // SYSTEM 계좌의 잔액이 Long 범위를 벗어나거나 서버 코드의 산술 연산이 실패했을 때.
    // 클라이언트가 해결할 수 없으므로 500으로 응답하고 원인은 로그에만 남긴다.
    @ExceptionHandler(ArithmeticException::class)
    fun handleArithmetic(e: ArithmeticException): ResponseEntity<ErrorResponse> {
        log.error("예상하지 못한 산술 연산 오류", e)
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.")
    }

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
