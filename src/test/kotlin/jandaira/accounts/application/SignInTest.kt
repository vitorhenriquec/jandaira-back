package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.SessionToken
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private val SCHOOL = ClientNetwork(byteArrayOf(10, 0, 0, 1))
private val HOME = ClientNetwork(byteArrayOf(10, 0, 0, 2))
private val FIFTEEN_MINUTES = Duration.ofMinutes(15)

class SignInTest {
    private val accounts = InMemoryAccounts()
    private val sessions = InMemorySessions()
    private val passwordHasher = CountingPasswordHasher()
    private val clock = ManualClock()
    private val openSession = OpenSession(sessions, NumberedSessionTokens(), clock)
    private val failedSignIns = InMemoryFailedSignIns()
    private val countedSignUps = InMemoryCountedSignUps()
    private val readSignUpWait = ReadSignUpWait(countedSignUps, clock)
    private val concludeSignUp = ConcludeSignUp(
        countedSignUps, readSignUpWait, accounts, openSession, InMemoryAccountEvents(), InMemoryConfirmationRequests(), clock,
    )
    private val createAccount = CreateAccount(passwordHasher, readSignUpWait, concludeSignUp)
    private val readSignInWait = ReadSignInWait(failedSignIns, clock)
    private val countPasswordCheck = CountPasswordCheck(readSignInWait, failedSignIns, accounts, clock)
    private val concludeSignIn = ConcludeSignIn(countPasswordCheck, openSession)
    private val signIn = SignIn(accounts, passwordHasher, readSignInWait, concludeSignIn)

    @BeforeEach
    fun `Ana and Bia have accounts, and no session is open`() {
        createAccount.execute("Ana", "ana@exemplo.com", "Bola#73fim", SCHOOL, null)
        createAccount.execute("Bia", "bia@exemplo.com", "Aa#73bcdef", SCHOOL, null)
        sessions.open.clear()
        passwordHasher.count = 0
    }

    @Test
    fun `opens the account whose e-mail and password match`() {
        val opened = open(" ANA@exemplo.com ", "Bola#73fim")

        val ana = accounts.byEmail.getValue("ana@exemplo.com")
        assertEquals(ana.id, opened.session.accountId)
        assertEquals("Ana", opened.session.accountName)
        assertEquals("ana@exemplo.com", opened.session.accountEmail)
        assertEquals(false, opened.session.isEmailConfirmed)
        assertEquals(mapOf(opened.token.value to ana.id), sessions.open)
        assertEquals(1, passwordHasher.count)
    }

    @Test
    fun `the session says the e-mail is confirmed once the account confirms it`() {
        accounts.confirmEmail(accounts.byEmail.getValue("ana@exemplo.com").id, clock.instant())

        assertTrue(open("ana@exemplo.com", "Bola#73fim").session.isEmailConfirmed)
    }

    @Test
    fun `every refusal costs one calculation, opens nothing and closes nobody`() {
        val open = open("ana@exemplo.com", "Bola#73fim")
        val refused = listOf(
            "ninguem@exemplo.com" to "Bola#73fim",
            "ana@exemplo.com" to "Bola#73fin",
            "ana@exemplo.com" to "curta",
            "ana@exemplo.com" to "",
            "ana@exemplo" to "Bola#73fim",
            "" to "",
        )
        refused.forEach { (email, password) ->
            passwordHasher.count = 0
            assertEquals(SignInResult.Refused, attempt(email, password, previousToken = open.token), "$email $password")
            assertEquals(1, passwordHasher.count, "$email $password")
            assertEquals(setOf(open.token.value), sessions.open.keys)
        }
    }

    @Test
    fun `the decoy never opens an account, even if a password matched it`() {
        assertEquals(SignInResult.Refused, attempt("ninguem@exemplo.com", "ninguém".reversed()))
        assertEquals(emptySet<String>(), sessions.open.keys)
    }

    @Test
    fun `closes the session that was open in this browser and keeps the others`() {
        val inThisBrowser = open("ana@exemplo.com", "Bola#73fim")
        val inAnother = open("ana@exemplo.com", "Bola#73fim")

        val bia = open("bia@exemplo.com", "Aa#73bcdef", previousToken = inThisBrowser.token)

        assertEquals(setOf(inAnother.token.value, bia.token.value), sessions.open.keys)
    }

    @Test
    fun `the sixth attempt waits, even with the right password, and costs no calculation`() {
        val open = open("ana@exemplo.com", "Bola#73fim")
        repeat(5) { assertEquals(SignInResult.Refused, attempt("ana@exemplo.com", "errada")) }
        passwordHasher.count = 0

        assertEquals(FIFTEEN_MINUTES, waitOf(attempt("ana@exemplo.com", "Bola#73fim", previousToken = open.token)))

        assertEquals(0, passwordHasher.count)
        assertEquals(setOf(open.token.value), sessions.open.keys)
    }

    @Test
    fun `trying during the wait neither counts nor makes it longer`() {
        repeat(5) { attempt("ana@exemplo.com", "errada") }
        clock.advance(Duration.ofMinutes(5))

        repeat(10) { assertEquals(Duration.ofMinutes(10), waitOf(attempt("ana@exemplo.com", "errada"))) }

        assertEquals(5, failedSignIns.size)
        clock.advance(Duration.ofMinutes(10))
        open("ana@exemplo.com", "Bola#73fim")
    }

    @Test
    fun `an attempt that was being calculated when the limit came learns nothing`() {
        val ana = accounts.byEmail.getValue("ana@exemplo.com")
        repeat(5) { attempt("ana@exemplo.com", "errada") }

        listOf(ana, null).forEach {
            assertEquals(FIFTEEN_MINUTES, waitOf(concludeSignIn.execute("ana@exemplo.com", SCHOOL, it, null)))
        }

        assertEquals(5, failedSignIns.size)
        assertTrue(sessions.open.isEmpty())
    }

    @Test
    fun `every conclusion takes the lock`() {
        attempt("ana@exemplo.com", "errada")
        attempt("ana@exemplo.com", "Bola#73fim")
        assertEquals(2, failedSignIns.locks)
    }

    @Test
    fun `an e-mail without an account, or one that is incomplete, counts the same way`() {
        listOf("ninguem@exemplo.com", "ana@exemplo", "").forEach { email ->
            repeat(5) { assertEquals(SignInResult.Refused, attempt(email, "errada")) }
            assertEquals(FIFTEEN_MINUTES, waitOf(attempt(email, "errada")), email)
        }
    }

    @Test
    fun `signing in clears the e-mail in every network, and never the network`() {
        listOf(SCHOOL, HOME).forEach { network -> repeat(4) { attempt("ana@exemplo.com", "errada", network) } }

        open("ana@exemplo.com", "Bola#73fim")

        listOf(SCHOOL, HOME).forEach { network ->
            assertEquals(emptyList<Any>(), failedSignIns.latestOf("ana@exemplo.com", network, 5))
            assertEquals(4, failedSignIns.latestOf(network, 100).size)
        }
    }

    @Test
    fun `when both limits block, the longer wait is the one that counts`() {
        repeat(5) { attempt("ana@exemplo.com", "errada") }
        clock.advance(Duration.ofMinutes(5))
        repeat(95) { attempt("pessoa-$it@exemplo.com", "errada") }

        assertEquals(FIFTEEN_MINUTES, waitOf(attempt("ana@exemplo.com", "Bola#73fim")))
        assertEquals(FIFTEEN_MINUTES, waitOf(attempt("bia@exemplo.com", "Aa#73bcdef")))
        open("bia@exemplo.com", "Aa#73bcdef", HOME)
    }

    @Test
    fun `AD-27 each wrong password counts for the account, and the right one starts the count again`() {
        listOf(SCHOOL, HOME).forEach { network -> repeat(3) { attempt("ana@exemplo.com", "errada", network) } }
        assertEquals(6, failedPasswordChecksOfAna())

        accounts.failedPasswordChecks["ana@exemplo.com"] = 99
        open("ana@exemplo.com", "Bola#73fim")

        assertEquals(0, failedPasswordChecksOfAna())
    }

    @Test
    fun `E01-REQ-06 with 100 failures the right password is refused like a wrong one, after one calculation`() {
        listOf(100, 150).forEach { failures ->
            accounts.failedPasswordChecks["ana@exemplo.com"] = failures
            passwordHasher.count = 0

            assertEquals(SignInResult.Refused, attempt("ana@exemplo.com", "Bola#73fim"))

            assertEquals(1, passwordHasher.count)
            assertEquals(failures + 1, failedPasswordChecksOfAna())
            assertTrue(sessions.open.isEmpty())
        }
        assertEquals(2, failedSignIns.latestOf("ana@exemplo.com", SCHOOL, 5).size)
    }

    @Test
    fun `AD-27 an attempt during the wait leaves the count of the account as it is`() {
        repeat(5) { attempt("ana@exemplo.com", "errada") }

        listOf("errada", "Bola#73fim").forEach { waitOf(attempt("ana@exemplo.com", it)) }

        assertEquals(5, failedPasswordChecksOfAna())
    }

    @Test
    fun `AD-27 the hundredth failure of another request, during the calculation, refuses the right password`() {
        accounts.failedPasswordChecks["ana@exemplo.com"] = 99
        duringTheNextCalculation { attempt("ana@exemplo.com", "errada", HOME) }

        assertEquals(SignInResult.Refused, attempt("ana@exemplo.com", "Bola#73fim"))

        assertTrue(sessions.open.isEmpty())
    }

    @Test
    fun `AD-31 a password changed during the calculation is refused, even with the count back at zero`() {
        val ana = accounts.byEmail.getValue("ana@exemplo.com").id
        duringTheNextCalculation { accounts.changePassword(ana, PasswordHash("nova")) }

        assertEquals(SignInResult.Refused, attempt("ana@exemplo.com", "Bola#73fim"))

        assertEquals(1, failedPasswordChecksOfAna())
        assertTrue(sessions.open.isEmpty())
    }

    @Test
    fun `AD-27 an e-mail without an account, or malformed, counts only for the wait`() {
        val emails = listOf("ninguem@exemplo.com", "ana@exemplo", "", "ana\u0000@exemplo.com")

        emails.forEach { assertEquals(SignInResult.Refused, attempt(it, "errada")) }

        assertEquals(emails.size, failedSignIns.size)
        assertEquals(emptyMap<String, Int>(), accounts.failedPasswordChecks)
    }

    private fun failedPasswordChecksOfAna() = accounts.failedPasswordChecks.getOrDefault("ana@exemplo.com", 0)

    /** Outro pedido termina enquanto a senha do próximo é calculada. */
    private fun duringTheNextCalculation(action: () -> Unit) {
        passwordHasher.whileMatching = {
            passwordHasher.whileMatching = {}
            action()
        }
    }

    private fun attempt(
        email: String,
        password: String,
        network: ClientNetwork = SCHOOL,
        previousToken: SessionToken? = null,
    ) = signIn.execute(email, password, network, previousToken)

    private fun open(
        email: String,
        password: String,
        network: ClientNetwork = SCHOOL,
        previousToken: SessionToken? = null,
    ) = (attempt(email, password, network, previousToken) as SignInResult.Opened).openedSession

    private fun waitOf(result: SignInResult) = (result as SignInResult.MustWait).remaining
}
