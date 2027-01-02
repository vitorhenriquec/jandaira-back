package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.ResetPermission
import jandaira.accounts.domain.SessionTokenHash
import jandaira.accounts.domain.Violation
import jandaira.accounts.domain.ViolationCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

private const val EMAIL = "ana@exemplo.com"
private const val NEW_PASSWORD = "Nuvem#82kt"

class ChangePasswordByCodeTest {
    private val clock = ManualClock()
    private val accounts = InMemoryAccounts()
    private val requests = InMemoryPasswordResetRequests()
    private val sessions = InMemorySessions()
    private val failedSignIns = InMemoryFailedSignIns()
    private val events = InMemoryAccountEvents()
    private val hasher = CountingPasswordHasher()
    private val conclude = ConcludePasswordChange(requests, accounts, sessions, failedSignIns, events, clock)
    private val changePasswordByCode = ChangePasswordByCode(requests, NumberedResetPermissions(), hasher, conclude, clock)
    private val network = ClientNetwork(byteArrayOf(10, 0, 0, 1))

    private val ana = checkNotNull(
        accounts.add((PersonName.check("Ana") as Accepted).value, (Email.check(EMAIL) as Accepted).value, PasswordHash("antiga")),
    )
    private val permission = ResetPermission("permissao-1")
    private val request = permitted(ana)

    @Test
    fun `changes the password, closes every session, forgets the failed sign-ins and opens none`() {
        sessions.open(ana, SessionTokenHash("celular".toByteArray()), clock.instant())
        sessions.open(ana, SessionTokenHash("computador".toByteArray()), clock.instant())
        val bia = AccountId(UUID.randomUUID())
        sessions.open(bia, SessionTokenHash("bia".toByteArray()), clock.instant())
        repeat(4) { failedSignIns.add(EMAIL, network, clock.instant()) }

        assertEquals(PasswordChange.Changed, changePasswordByCode.execute(permission, NEW_PASSWORD))

        assertEquals(NEW_PASSWORD.reversed(), accounts.findByEmail(email())?.passwordHash?.encoded)
        assertEquals(mapOf("bia" to bia), sessions.open, "as sessões de outra conta continuam")
        assertEquals(emptyList<Any>(), failedSignIns.latestOf(EMAIL, network, 5))
        assertEquals(clock.instant(), requests.row(request).usedAt)
    }

    @Test
    fun `AD-31 the new password starts the count of wrong passwords from zero, and only the new one is accepted`() {
        accounts.failedPasswordChecks[EMAIL] = 100

        changePasswordByCode.execute(permission, NEW_PASSWORD)

        assertEquals(null, accounts.failedPasswordChecks[EMAIL])
        assertFalse(accounts.acceptPassword(email(), PasswordHash("antiga")))
        assertTrue(accounts.acceptPassword(email(), PasswordHash(NEW_PASSWORD.reversed())))
    }

    @Test
    fun `an account never confirmed has the e-mail confirmed, since the code proved it`() {
        changePasswordByCode.execute(permission, NEW_PASSWORD)

        assertEquals(clock.instant(), accounts.emailConfirmedAt[ana])
    }

    @Test
    fun `every pending code of the e-mail stops being valid`() {
        val pending = requests.add(EMAIL, SCHOOL_NETWORK, ana, clock.instant())

        changePasswordByCode.execute(permission, NEW_PASSWORD)

        assertNotNull(requests.row(pending).replacedAt)
    }

    @Test
    fun `a password out of the rule is refused like in the sign-up, and the permission stays valid`() {
        val result = changePasswordByCode.execute(permission, "curta") as PasswordChange.Refused

        assertTrue(Violation(AccountField.PASSWORD, ViolationCode.TOO_SHORT) in result.violations)
        assertEquals(0, hasher.count, "nenhum cálculo de senha à toa")
        assertNull(requests.row(request).usedAt)
        assertEquals(PasswordChange.Changed, changePasswordByCode.execute(permission, NEW_PASSWORD))
    }

    @Test
    fun `15 minutes and 1 second after the right code, the password does not change`() {
        clock.advance(Duration.ofMinutes(15).plusSeconds(1))

        assertEquals(PasswordChange.Expired, changePasswordByCode.execute(permission, NEW_PASSWORD))

        assertEquals("antiga", accounts.findByEmail(email())?.passwordHash?.encoded)
        assertEquals(0, hasher.count)
    }

    @Test
    fun `without a permission, or with an unknown one, the password does not change`() {
        assertEquals(PasswordChange.Expired, changePasswordByCode.execute(null, NEW_PASSWORD))
        assertEquals(PasswordChange.Expired, changePasswordByCode.execute(ResetPermission("inventada"), NEW_PASSWORD))
        assertEquals("antiga", accounts.findByEmail(email())?.passwordHash?.encoded)
    }

    @Test
    fun `the permission changes the password once`() {
        changePasswordByCode.execute(permission, NEW_PASSWORD)

        assertEquals(PasswordChange.Expired, changePasswordByCode.execute(permission, "Outra#Senha8"))
        assertEquals(NEW_PASSWORD.reversed(), accounts.findByEmail(email())?.passwordHash?.encoded)
    }

    @Test
    fun `E01-REQ-44 each change records one event, with the request and the account`() {
        repeat(2) { changePasswordByCode.execute(permission, NEW_PASSWORD) }

        assertEquals(listOf(request to ana), events.passwordsChanged)
    }

    @Test
    fun `E01-REQ-44 a refused change records no event`() {
        changePasswordByCode.execute(permission, "curta")
        changePasswordByCode.execute(null, NEW_PASSWORD)
        clock.advance(Duration.ofMinutes(15))
        changePasswordByCode.execute(permission, NEW_PASSWORD)

        assertTrue(events.passwordsChanged.isEmpty())
    }

    private fun email() = (Email.check(EMAIL) as Accepted).value

    private fun permitted(account: AccountId): UUID {
        val id = requests.add(EMAIL, SCHOOL_NETWORK, account, clock.instant())
        requests.row(id).sentAt = clock.instant()
        requests.grantPermission(
            id, NumberedResetPermissions().hash(permission), clock.instant() + Duration.ofMinutes(15),
        )
        return id
    }
}
