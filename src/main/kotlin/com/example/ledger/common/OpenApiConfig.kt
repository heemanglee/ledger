package com.example.ledger.common

import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.info.Info
import org.springframework.context.annotation.Configuration

@Configuration
@OpenAPIDefinition(
    info = Info(title = "Ledger API", version = "v1", description = "회원, 계좌, 입금, 출금, 이체를 다루는 가계부 API"),
)
class OpenApiConfig
