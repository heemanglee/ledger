package com.example.ledger.support

import org.springframework.dao.DataAccessException
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** MySQL 오류 코드: Check constraint '%s' is violated. */
const val ER_CHECK_CONSTRAINT_VIOLATED = 3819

/** MySQL 오류 코드: 유니크 제약 위반 */
const val ER_DUP_ENTRY = 1062

/** MySQL 오류 코드: 다른 행이 참조하는 행을 지우거나 바꿀 때의 FK 위반 */
const val ER_ROW_IS_REFERENCED = 1451

/** MySQL 오류 코드: 참조할 행이 없는 값을 넣을 때의 FK 위반 */
const val ER_NO_REFERENCED_ROW = 1452

/**
 * [statement]가 지정한 제약 때문에 거절되는지 확인한다.
 *
 * Spring은 MySQL check 제약 위반(3819, SQLState HY000)을 DataIntegrityViolationException으로 분류하지 못한다.
 * 그래서 예외 타입 대신 원인 SQLException의 오류 코드와 제약 이름으로 확인한다.
 */
fun assertConstraintViolation(
    errorCode: Int,
    constraint: String,
    statement: () -> Unit,
) {
    val e = assertFailsWith<DataAccessException> { statement() }
    val sqlException = assertIs<SQLException>(e.mostSpecificCause)
    val message = sqlException.message.orEmpty()
    assertEquals(errorCode, sqlException.errorCode, message)
    assertTrue(message.contains(constraint, ignoreCase = true), "예상한 제약($constraint)이 아닙니다: $message")
}
