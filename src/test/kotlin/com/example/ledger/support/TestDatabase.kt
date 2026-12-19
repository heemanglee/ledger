package com.example.ledger.support

import org.junit.jupiter.api.condition.DisabledIfSystemProperty
import org.junit.jupiter.api.condition.EnabledIfSystemProperty

// 테스트 DB는 spring.profiles.active 시스템 프로퍼티로 정한다.
// ./gradlew test 는 H2, ./gradlew test -PtestDb=mysql 은 mysql 프로필(MySQL 컨테이너)로 실행된다(build.gradle.kts).
private const val MYSQL_PROFILE = ".*\\bmysql\\b.*"

/** H2로 테스트할 때만 실행한다. mysql 프로필이면 Spring 컨텍스트를 띄우기 전에 건너뛴다. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@DisabledIfSystemProperty(named = "spring.profiles.active", matches = MYSQL_PROFILE, disabledReason = "H2 전용 테스트")
annotation class H2Only

/** mysql 프로필로 테스트할 때만 실행한다. H2로 테스트하면 MySQL 컨테이너를 띄우지 않고 건너뛴다. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@EnabledIfSystemProperty(named = "spring.profiles.active", matches = MYSQL_PROFILE, disabledReason = "MySQL 전용 테스트")
annotation class MySqlOnly
