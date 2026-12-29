package com.example.ledger.common

import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.info.Info
import io.swagger.v3.oas.annotations.servers.Server
import org.springframework.context.annotation.Configuration

@Configuration
@OpenAPIDefinition(
    info = Info(title = "Ledger API", version = "v1", description = "회원, 계좌, 입금, 출금, 이체를 다루는 가계부 API"),
    // 지정하지 않으면 스펙을 요청한 주소와 포트가 들어가므로, 스펙을 제공하는 서버 자신을 가리키는 상대 경로로 고정한다.
    servers = [Server(url = "/", description = "로컬 실행 시 http://localhost:8080")],
)
class OpenApiConfig
