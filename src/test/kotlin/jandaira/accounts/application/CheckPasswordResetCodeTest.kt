package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.AccountId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

private const val EMAIL = "ana@exemplo.com"

class CheckPasswordResetCodeTest {
    private val requests = InMemoryPasswordResetRequests()
    private val codes = NumberedResetCodes()
    private val clock = ManualClock()
    private val checkPasswordResetCode = CheckPasswordResetCode(requests, codes, NumberedResetPermissions(), clock)
    private val ana = AccountId(UUID.randomUUID())

    @Test
    fun `the right code gives the permission for 15 minutes, kept only as a digest`() {
        val request = sent("482913")

        val result = checkPasswordResetCode.execute(" Ana@Exemplo.com ", "482 913") as ResetCodeCheck.Granted

        assertEquals("permissao-1", result.permission.value)
        assertEquals("1-oassimrep", requests.row(request).permissionHash)
        assertEquals(clock.instant() + Duration.ofMinutes(15), requests.row(request).permissionExpiresAt)
    }

    @Test
    fun `a code that no request of the e-mail has is wrong`() {
        sent("482913")

        assertEquals(ResetCodeCheck.Wrong, checkPasswordResetCode.execute(EMAIL, "482914"))
        assertEquals(ResetCodeCheck.Wrong, checkPasswordResetCode.execute("bia@exemplo.com", "482913"))
    }

    @Test
    fun `any code for an e-mail without an account is wrong`() {
        requests.add("bia@exemplo.com", null, clock.instant())

        assertEquals(ResetCodeCheck.Wrong, checkPasswordResetCode.execute("bia@exemplo.com", "000001"))
        assertEquals(ResetCodeCheck.Wrong, checkPasswordResetCode.execute("bia@exemplo.com", ""))
    }

    @Test
    fun `a code with 15 minutes and 1 second is gone, and gives no permission`() {
        val request = sent("482913")
        clock.advance(Duration.ofMinutes(15).plusSeconds(1))

        assertEquals(ResetCodeCheck.Gone, checkPasswordResetCode.execute(EMAIL, "482913"))
        assertNull(requests.row(request).permissionHash)
    }

    @Test
    fun `a code replaced by a newer one is gone`() {
        val older = sent("482913")
        requests.row(older).replacedAt = clock.instant()

        assertEquals(ResetCodeCheck.Gone, checkPasswordResetCode.execute(EMAIL, "482913"))
    }

    @Test
    fun `a code already used is gone`() {
        val used = sent("482913")
        requests.row(used).usedAt = clock.instant()

        assertEquals(ResetCodeCheck.Gone, checkPasswordResetCode.execute(EMAIL, "482913"))
    }

    @Test
    fun `checking a valid code again gives another permission, in place of the previous one`() {
        val request = sent("482913")
        checkPasswordResetCode.execute(EMAIL, "482913")

        val again = checkPasswordResetCode.execute(EMAIL, "482913") as ResetCodeCheck.Granted

        assertEquals("permissao-2", again.permission.value)
        assertEquals("2-oassimrep", requests.row(request).permissionHash)
    }

    private fun sent(code: String): UUID {
        val request = requests.add(EMAIL, ana, clock.instant())
        requests.row(request).codeHash = "$EMAIL:$code".reversed()
        requests.row(request).sentAt = clock.instant()
        return request
    }
}
