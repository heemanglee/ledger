package com.example.ledger.member

import com.example.ledger.account.AccountResponse
import com.example.ledger.account.AccountService
import com.example.ledger.common.EXAMPLE_DUPLICATE_EMAIL
import com.example.ledger.common.EXAMPLE_MEMBER
import com.example.ledger.common.EXAMPLE_MEMBER_ACCOUNTS
import com.example.ledger.common.EXAMPLE_MEMBER_NOT_FOUND
import com.example.ledger.common.ErrorResponse
import com.example.ledger.common.MEMBER_ID_HEADER
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@RestController
@RequestMapping("/members")
class MemberController(
    private val memberService: MemberService,
    private val accountService: AccountService,
) {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "createMember", summary = "회원 가입")
    @ApiResponse(
        responseCode = "201",
        description = "회원 가입 성공",
        content = [
            Content(
                schema = Schema(implementation = MemberResponse::class),
                examples = [
                    ExampleObject(name = "회원 가입 성공", value = EXAMPLE_MEMBER),
                ],
            ),
        ],
    )
    @ApiResponse(
        responseCode = "409",
        description = "이미 사용 중인 이메일",
        content = [
            Content(
                schema = Schema(implementation = ErrorResponse::class),
                examples = [
                    ExampleObject(name = "이메일 중복", value = EXAMPLE_DUPLICATE_EMAIL),
                ],
            ),
        ],
    )
    fun create(
        @Valid @RequestBody request: CreateMemberRequest,
    ): MemberResponse = MemberResponse.from(memberService.create(request.name!!, request.email!!))

    @GetMapping("/me")
    @ResponseStatus(HttpStatus.OK)
    @Operation(operationId = "getMember", summary = "회원 조회")
    @ApiResponse(
        responseCode = "200",
        description = "회원 조회 성공",
        content = [
            Content(
                schema = Schema(implementation = MemberResponse::class),
                examples = [
                    ExampleObject(name = "회원 조회 성공", value = EXAMPLE_MEMBER),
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
    fun get(
        @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
    ): MemberResponse = MemberResponse.from(memberService.getMember(memberId))

    @GetMapping("/me/accounts")
    @ResponseStatus(HttpStatus.OK)
    @Operation(operationId = "getMemberAccounts", summary = "회원의 계좌 목록 조회")
    @ApiResponse(
        responseCode = "200",
        description = "계좌 목록 조회 성공",
        content = [
            Content(
                array = ArraySchema(schema = Schema(implementation = AccountResponse::class)),
                examples = [
                    ExampleObject(name = "계좌 목록 조회 성공", value = EXAMPLE_MEMBER_ACCOUNTS),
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
    fun accounts(
        @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
    ): List<AccountResponse> = accountService.getAccountsOfMember(memberId).map { AccountResponse.from(it) }
}

data class CreateMemberRequest(
    @field:NotBlank(message = "이름은 비어 있을 수 없습니다.")
    val name: String?,
    @field:NotBlank(message = "이메일은 비어 있을 수 없습니다.")
    // 형식 검증은 @ 포함 여부만 본다.
    @field:Pattern(regexp = "\\s*|.*@.*", message = "이메일 형식이 올바르지 않습니다.")
    val email: String?,
)

data class MemberResponse(
    val id: Long,
    val name: String,
    val email: String,
    val emailVerified: Boolean,
    val createdAt: Instant,
) {
    companion object {
        fun from(member: Member) =
            MemberResponse(member.id!!, member.name, member.email, member.emailVerified, member.createdAt)
    }
}
