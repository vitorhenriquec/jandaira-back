package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.AccountId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

private const val EMAIL = "ana@exemplo.com"
private const val WRONG_CODE = "999999"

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

        assertEquals(ResetCodeCheck.Wrong(4), checkPasswordResetCode.execute(EMAIL, "482914"))
    }

    @Test
    fun `an e-mail without an account counts the errors and answers the same`() {
        sent("482913")
        requests.add("bia@exemplo.com", SCHOOL_NETWORK, null, clock.instant())

        val (withAccount, withoutAccount) = listOf(EMAIL, "bia@exemplo.com").map { email -> List(6) { fail(email) } }

        assertEquals(withAccount, withoutAccount)
    }

    @Test
    fun `an e-mail without any request has nothing to try`() {
        sent("482913")

        assertEquals(ResetCodeCheck.Gone, checkPasswordResetCode.execute("bia@exemplo.com", "482913"))
        assertEquals(1, requests.rows.size)
    }

    @Test
    fun `an empty, incomplete or long code is not an attempt, and reads nothing`() {
        val request = sent("482913")

        listOf("", " - ", "4829", "4829131").forEach {
            assertEquals(ResetCodeCheck.Malformed, checkPasswordResetCode.execute(EMAIL, it), it)
            assertEquals(ResetCodeCheck.Malformed, checkPasswordResetCode.execute("bia@exemplo.com", it), it)
        }

        assertEquals(emptyList<String>(), requests.calls)
        assertEquals(0, requests.row(request).failedAttempts)
    }

    @Test
    fun `the e-mail is locked before anything is read`() {
        sent("482913")

        checkPasswordResetCode.execute(" Ana@Exemplo.com ", WRONG_CODE)

        assertEquals("lock $EMAIL", requests.calls.first())
    }

    @Test
    fun `the first four errors say how many attempts are left, and the fifth ends the code, even the right one`() {
        val request = sent("482913")

        val answers = List(7) { fail(EMAIL) }

        assertEquals(List(4) { ResetCodeCheck.Wrong(4 - it) } + List(3) { ResetCodeCheck.Gone }, answers)
        assertEquals(5, requests.row(request).failedAttempts)
        assertEquals(ResetCodeCheck.Gone, checkPasswordResetCode.execute(EMAIL, "482913"))
        assertNull(requests.row(request).permissionHash)
    }

    @Test
    fun `the right code is still accepted after 4 errors`() {
        sent("482913")
        repeat(4) { fail(EMAIL) }

        assertInstanceOf(ResetCodeCheck.Granted::class.java, checkPasswordResetCode.execute(EMAIL, "482913"))
    }

    @Test
    fun `while the new message is not sent, an error counts for both codes, and the answer is about the new one`() {
        val older = sent("482913")
        repeat(3) { fail(EMAIL) }
        val newer = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())

        assertEquals(ResetCodeCheck.Wrong(4), fail(EMAIL))
        assertEquals(ResetCodeCheck.Wrong(3), fail(EMAIL))

        assertEquals(5 to 2, requests.row(older).failedAttempts to requests.row(newer).failedAttempts)
        assertEquals(ResetCodeCheck.Gone, checkPasswordResetCode.execute(EMAIL, "482913"))
    }

    @Test
    fun `a wrong code counts for the last request, even expired or used, and never for an older one that ended`() {
        val replaced = sent("111111")
        requests.row(replaced).replacedAt = clock.instant()
        val last = sent("482913")
        requests.row(last).usedAt = clock.instant()
        clock.advance(Duration.ofMinutes(16))

        assertEquals(ResetCodeCheck.Wrong(4), fail(EMAIL))

        assertEquals(0 to 1, requests.row(replaced).failedAttempts to requests.row(last).failedAttempts)
    }

    @Test
    fun `a code with 15 minutes and 1 second is gone, and gives no permission`() {
        val request = sent("482913")
        clock.advance(Duration.ofMinutes(15).plusSeconds(1))

        assertEquals(ResetCodeCheck.Gone, checkPasswordResetCode.execute(EMAIL, "482913"))
        assertNull(requests.row(request).permissionHash)
        assertEquals(0, requests.row(request).failedAttempts, "o código vencido não conta como erro")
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

    private fun fail(email: String) = checkPasswordResetCode.execute(email, WRONG_CODE)

    private fun sent(code: String): UUID {
        val request = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())
        requests.row(request).codeHash = "$EMAIL:$code".reversed()
        requests.row(request).sentAt = clock.instant()
        return request
    }
}
