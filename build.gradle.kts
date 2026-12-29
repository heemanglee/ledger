plugins {
    kotlin("jvm") version "2.2.21"
    kotlin("plugin.spring") version "2.2.21"
    kotlin("plugin.jpa") version "2.2.21"
    id("org.springframework.boot") version "3.5.8"
    id("io.spring.dependency-management") version "1.1.7"
    // 코드 포맷 검사와 자동 수정: ktlint 규칙은 .editorconfig에서 읽는다
    id("com.diffplug.spotless") version "7.0.2"
    // OpenAPI 스펙을 docs/api/openapi.yaml 파일로 저장한다.
    // 실행 명령어: ./gradlew generateOpenApiDocs
    id("org.springdoc.openapi-gradle-plugin") version "2.1.0"
}

group = "com.example"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    // 요청 DTO 형식 검증(@NotBlank 등)을 컨트롤러에서 처리해, 잘못된 값이 서비스까지 가기 전에 400으로 거절한다
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:2.10.3")
    runtimeOnly("com.mysql:mysql-connector-j")
    // 스키마 생성과 변경을 Hibernate(ddl-auto) 대신 db/migration의 SQL 스크립트로 관리한다
    implementation("org.flywaydb:flyway-core")
    runtimeOnly("org.flywaydb:flyway-mysql")
    // p6spy: 쿼리 로그의 ? 자리에 실제 바인딩 값을 넣어 출력
    implementation("com.github.gavlyukovskiy:p6spy-spring-boot-starter:1.12.1")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // 테스트 기본값은 운영과 같은 MySQL 8.4.13이다. jdbc:tc: URL이 Testcontainers로 컨테이너를 띄운다.
    testRuntimeOnly("org.testcontainers:mysql")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

// 지연 로딩 사용하기 위해선 프록시 클래스가 엔티티 클래스를 상속할 수 있어야 하므로, final -> open으로 변경한다.
allOpen {
    annotation("jakarta.persistence.Entity")
}

tasks.withType<Test> {
    useJUnitPlatform()
    // MySQL(Testcontainers 8.4.13)로 테스트한다. Docker가 실행 중이어야 한다.
}

spotless {
    kotlin {
        target("src/**/*.kt")
        ktlint()
    }
    kotlinGradle {
        ktlint()
    }
}

// 8081 포트로 앱을 실행 후, API 스펙을 docs/api/openapi.yaml로 저장한다.
val openApiDocsPort = 8081
openApi {
    apiDocsUrl.set("http://localhost:$openApiDocsPort/v3/api-docs.yaml")
    outputDir.set(layout.projectDirectory.dir("docs/api"))
    outputFileName.set("openapi.yaml")
    customBootRun {
        args.set(listOf("--server.port=$openApiDocsPort"))
    }
}
