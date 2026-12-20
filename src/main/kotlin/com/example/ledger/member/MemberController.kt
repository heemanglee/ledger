package com.example.ledger.member

import com.example.ledger.account.AccountResponse
import com.example.ledger.account.AccountService
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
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
    fun create(
        @Valid @RequestBody request: CreateMemberRequest,
    ): MemberResponse = MemberResponse.from(memberService.create(request.name!!, request.email!!))

    @GetMapping("/{id}")
    fun get(
        @PathVariable id: Long,
    ): MemberResponse = MemberResponse.from(memberService.getMember(id))

    @GetMapping("/{id}/accounts")
    fun accounts(
        @PathVariable id: Long,
    ): List<AccountResponse> = accountService.getAccountsOfMember(id).map { AccountResponse.from(it) }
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
