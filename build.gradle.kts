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
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    runtimeOnly("com.h2database:h2")
    // 스키마 생성과 변경을 Hibernate(ddl-auto) 대신 db/migration의 SQL 스크립트로 관리한다
    implementation("org.flywaydb:flyway-core")
    // p6spy: 쿼리 로그의 ? 자리에 실제 바인딩 값을 넣어 출력
    implementation("com.github.gavlyukovskiy:p6spy-spring-boot-starter:1.12.1")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // mysql 프로필 테스트: jdbc:tc: URL로 MySQL 컨테이너를 띄우고, Flyway가 MySQL 문법으로 마이그레이션한다
    testRuntimeOnly("org.testcontainers:mysql")
    testRuntimeOnly("com.mysql:mysql-connector-j")
    testRuntimeOnly("org.flywaydb:flyway-mysql")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    // 기본은 H2로 테스트한다. ./gradlew test -PtestDb=mysql 로 실행하면 mysql 프로필(MySQL 컨테이너)로 테스트한다.
    // DB별 테스트 클래스는 이 시스템 프로퍼티를 보고 실행 여부를 정한다(@H2Only, @MySqlOnly).
    if (project.findProperty("testDb") == "mysql") {
        systemProperty("spring.profiles.active", "mysql")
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
