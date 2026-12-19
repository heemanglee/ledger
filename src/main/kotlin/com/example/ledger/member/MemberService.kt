package com.example.ledger.member

import com.example.ledger.common.DuplicateEmailException
import com.example.ledger.common.MemberNotFoundException
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

private const val EMAIL_UNIQUE_CONSTRAINT = "uk_members_email"

@Service
class MemberService(
    private val memberRepository: MemberRepository,
) {
    @Transactional
    fun create(
        name: String,
        email: String,
    ): Member {
        val normalizedEmail = email.trim().lowercase()
        // 이메일 인증 여부와 상관없이, 등록된 이메일이 있다면 중복 예외를 발생시킨다.
        if (memberRepository.existsByEmail(normalizedEmail)) throw DuplicateEmailException(normalizedEmail)

        return try {
            // Member는 IDENTITY 전략을 사용하고 있으므로 save를 사용해도 DB에서 유니크 제약 조건이 걸릴 수 있다.
            memberRepository.save(Member(name = name, email = normalizedEmail, emailVerified = true))
        } catch (e: DataIntegrityViolationException) {
            // 다른 무결성 위반(컬럼 길이 초과 등)까지 409로 바꾸지 않도록 email unique 제약 위반만 변환한다.
            if (isEmailUniqueViolation(e)) throw DuplicateEmailException(normalizedEmail)
            throw e
        }
    }

    @Transactional(readOnly = true)
    fun getMember(memberId: Long): Member =
        memberRepository.findById(memberId).orElseThrow { MemberNotFoundException(memberId) }

    private fun isEmailUniqueViolation(e: DataIntegrityViolationException): Boolean {
        val constraintName = (e.cause as? ConstraintViolationException)?.constraintName
        val text = constraintName ?: e.mostSpecificCause.message.orEmpty()
        return text.contains(EMAIL_UNIQUE_CONSTRAINT, ignoreCase = true)
    }
}
