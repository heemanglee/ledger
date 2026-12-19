package com.example.ledger.support

import org.junit.jupiter.api.condition.DisabledIfSystemProperty
import org.junit.jupiter.api.condition.EnabledIfSystemProperty

// 테스트 DB는 기본이 MySQL(Testcontainers)이다. H2 격리 수준 비교 테스트만 h2 프로필에서 실행한다.
// ./gradlew test 는 MySQL, ./gradlew test -PtestDb=h2 는 h2 프로필로 실행된다(build.gradle.kts).
private const val H2_PROFILE = ".*\\bh2\\b.*"

/** h2 프로필로 테스트할 때만 실행한다. 기본(MySQL) 실행에서는 Spring 컨텍스트를 띄우기 전에 건너뛴다. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@EnabledIfSystemProperty(named = "spring.profiles.active", matches = H2_PROFILE, disabledReason = "H2 전용 테스트")
annotation class H2Only

/** 기본(MySQL) 테스트에서만 실행한다. h2 프로필이면 MySQL 컨테이너를 띄우지 않고 건너뛴다. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@DisabledIfSystemProperty(named = "spring.profiles.active", matches = H2_PROFILE, disabledReason = "MySQL 전용 테스트")
annotation class MySqlOnly
