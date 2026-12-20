package jandaira.accounts.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class RequestedRoleTest {
    private val change = UUID.randomUUID()

    @Test
    fun `accepts the role of reviewer and no role, with a change or with none`() {
        val given = checkNotNull(check(WrittenValue("REVIEWER"), WrittenValue("$change")))
        assertEquals(Role.REVIEWER to change, given.role to given.lastChange)

        val taken = checkNotNull(check(WrittenValue(null), WrittenValue(null)))
        assertEquals(null to null, taken.role to taken.lastChange)
    }

    @Test
    fun `accepts the role of administrator, and asks for the password to give it or to take it`() {
        val given = checkNotNull(check(WrittenValue("ADMINISTRATOR"), WrittenValue(null)))
        assertEquals(Role.ADMINISTRATOR, given.role)
        listOf(null, Role.REVIEWER).forEach { assertTrue(given.needsPassword(it)) }

        listOf("REVIEWER", null).map { checkNotNull(check(WrittenValue(it), WrittenValue(null))) }.forEach {
            assertTrue(it.needsPassword(Role.ADMINISTRATOR))
            listOf(null, Role.REVIEWER).forEach { current -> assertFalse(it.needsPassword(current)) }
        }
    }

    @Test
    fun `a missing or empty password is no password, and one that is not text refuses the request`() {
        listOf(null, "").forEach { assertNull(checkNotNull(checkWith(WrittenValue(it))).password) }
        assertEquals(" ", checkWith(WrittenValue(" "))?.password)
        assertNull(checkWith(null))
    }

    private fun checkWith(password: WrittenValue?) =
        RequestedRole.check(RequestedRoleText("conta", WrittenValue(null), WrittenValue(null), password))

    @Test
    fun `refuses any other role`() {
        listOf("administrator", "reviewer", "AUTHOR", "", "null").forEach {
            assertNull(check(WrittenValue(it), WrittenValue(null)), it)
        }
    }

    @Test
    fun `refuses a change that is not an identifier`() {
        listOf("", "abc", "1-1-1-1-1", "$change ", "null").forEach {
            assertNull(check(WrittenValue(null), WrittenValue(it)), it)
        }
    }

    @Test
    fun `a missing field is not the same as a written null`() {
        assertNull(check(null, WrittenValue(null)))
        assertNull(check(WrittenValue(null), null))
        assertNotNull(check(WrittenValue(null), WrittenValue(null)))
    }

    private fun check(role: WrittenValue?, lastChange: WrittenValue?) =
        RequestedRole.check(RequestedRoleText("conta", role, lastChange))
}
