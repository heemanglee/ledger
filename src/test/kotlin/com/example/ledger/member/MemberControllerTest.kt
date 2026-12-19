package com.example.ledger.member

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.annotation.Transactional

// AccountControllerTest와 같이 컨트롤러 → 서비스 → JPA → DB까지 실제로 거쳐 예외 매핑(409/404/400)과 저장 결과를 검증한다.
// MockMvc 요청은 테스트와 같은 스레드에서 실행되므로 @Transactional 롤백으로 테스트 간 데이터가 정리된다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MemberControllerTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var objectMapper: ObjectMapper

    private val missingId = 999_999L

    private fun body(
        name: String?,
        email: String?,
    ) = objectMapper.writeValueAsString(mapOf("name" to name, "email" to email))

    private fun createMember(
        name: String?,
        email: String?,
    ) = mockMvc.perform(post("/members").contentType(MediaType.APPLICATION_JSON).content(body(name, email)))

    // ---- 회원 생성 ----

    @Test
    fun `회원을 생성하면 상태 코드 201과 인증된 이메일을 돌려준다`() {
        createMember("홍길동", "hong@example.com")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").isNumber)
            .andExpect(jsonPath("$.name").value("홍길동"))
            .andExpect(jsonPath("$.email").value("hong@example.com"))
            .andExpect(jsonPath("$.emailVerified").value(true))
            .andExpect(jsonPath("$.createdAt").isNotEmpty)
    }

    @Test
    fun `이메일은 앞뒤 공백을 지우고 소문자로 저장한다`() {
        createMember("홍길동", "  Hong@Example.COM ")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.email").value("hong@example.com"))
    }

    @Test
    fun `같은 이메일로 다시 생성하면 409`() {
        createMember("홍길동", "dup@example.com").andExpect(status().isCreated)

        createMember("임꺽정", "dup@example.com")
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.message").value("이미 사용 중인 이메일입니다. (email: dup@example.com)"))
    }

    @Test
    fun `대소문자만 다른 이메일로 생성하면 409`() {
        createMember("홍길동", "case@example.com").andExpect(status().isCreated)

        createMember("임꺽정", " CASE@Example.com ").andExpect(status().isConflict)
    }

    @Test
    fun `빈 이름이면 400`() {
        createMember("  ", "blank-name@example.com")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("이름은 비어 있을 수 없습니다."))
    }

    @Test
    fun `이름이 없으면 400`() {
        createMember(null, "no-name@example.com").andExpect(status().isBadRequest)
    }

    @Test
    fun `이름과 이메일이 모두 잘못되면 두 메시지를 함께 돌려준다`() {
        createMember("", "no-at-sign")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("이메일 형식이 올바르지 않습니다. 이름은 비어 있을 수 없습니다."))
    }

    @Test
    fun `빈 이메일이면 400`() {
        createMember("홍길동", "  ")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("이메일은 비어 있을 수 없습니다."))
    }

    @Test
    fun `@가 없는 이메일이면 400`() {
        createMember("홍길동", "no-at-sign.example.com")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("이메일 형식이 올바르지 않습니다."))
    }

    // ---- 회원 조회 ----

    @Test
    fun `생성한 회원을 조회하면 같은 응답을 돌려준다`() {
        val created =
            createMember("홍길동", "get@example.com")
                .andExpect(status().isCreated)
                .andReturn()
                .response.contentAsString
        val id = objectMapper.readTree(created)["id"].asLong()

        val fetched =
            mockMvc
                .perform(get("/members/$id"))
                .andExpect(status().isOk)
                .andReturn()
                .response.contentAsString

        assert(objectMapper.readTree(fetched) == objectMapper.readTree(created))
    }

    @Test
    fun `없는 회원을 조회하면 404`() {
        mockMvc
            .perform(get("/members/$missingId"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("회원을 찾을 수 없습니다. (id: $missingId)"))
    }
}
