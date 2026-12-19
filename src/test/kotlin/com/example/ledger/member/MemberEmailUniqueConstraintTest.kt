package com.example.ledger.member

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doReturn
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.annotation.Transactional

// 동시 요청이 서비스의 중복 조회를 함께 통과한 상황을 재현한다.
// 중복 조회가 항상 false를 돌려주게 해서, 두 번째 insert가 DB unique 제약(uk_members_email)에 걸리게 만든다.
// 이때 DataIntegrityViolationException이 500이 아니라 409로 응답되는지 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MemberEmailUniqueConstraintTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var objectMapper: ObjectMapper

    @MockitoSpyBean lateinit var memberRepository: MemberRepository

    private fun createMember(email: String) =
        mockMvc.perform(
            post("/members")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf("name" to "홍길동", "email" to email))),
        )

    @Test
    fun `중복 조회를 통과해도 DB unique 제약에 걸리면 409`() {
        doReturn(false).`when`(memberRepository).existsByEmail(anyString())

        createMember("race@example.com").andExpect(status().isCreated)
        createMember("RACE@example.com").andExpect(status().isConflict)
    }
}
