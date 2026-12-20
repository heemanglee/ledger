plugins {
    kotlin("jvm") version "2.2.21"
    kotlin("plugin.spring") version "2.2.21"
    kotlin("plugin.jpa") version "2.2.21"
    id("org.springframework.boot") version "3.5.8"
    id("io.spring.dependency-management") version "1.1.7"
    // 코드 포맷 검사와 자동 수정: ktlint 규칙은 .editorconfig에서 읽는다
    id("com.diffplug.spotless") version "7.0.2"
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
    // H2는 운영에 넣지 않는다. 격리 수준 비교 테스트(READ_COMMITTED, REPEATABLE_READ)를 h2 프로필로 돌릴 때만 쓴다.
    testRuntimeOnly("com.h2database:h2")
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
    // 기본은 MySQL(Testcontainers 8.4.13)로 테스트한다. Docker가 실행 중이어야 한다.
    // ./gradlew test -PtestDb=h2 로 실행하면 h2 프로필(H2 인메모리)로 테스트한다.
    // DB별 테스트 클래스는 이 시스템 프로퍼티를 보고 실행 여부를 정한다(@H2Only, @MySqlOnly).
    if (project.findProperty("testDb") == "h2") {
        systemProperty("spring.profiles.active", "h2")
    }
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
