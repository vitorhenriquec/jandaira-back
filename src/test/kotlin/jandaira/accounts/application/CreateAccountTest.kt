package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.CountedSignUp
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.SignUpLimit
import jandaira.accounts.domain.Violation
import jandaira.accounts.domain.ViolationCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class CreateAccountTest {
    private val accounts = InMemoryAccounts()
    private val sessions = InMemorySessions()
    private val passwordHasher = CountingPasswordHasher()
    private val events = InMemoryAccountEvents()
    private val confirmationRequests = InMemoryConfirmationRequests()
    private val clock = ManualClock()
    private val countedSignUps = InMemoryCountedSignUps()
    private val readSignUpWait = ReadSignUpWait(countedSignUps, clock)
    private val concludeSignUp = ConcludeSignUp(
        countedSignUps, readSignUpWait, accounts, OpenSession(sessions, NumberedSessionTokens(), clock), events,
        confirmationRequests, clock,
    )
    private val createAccount = CreateAccount(passwordHasher, readSignUpWait, concludeSignUp)

    @Test
    fun `creates the account and opens its session`() {
        val opened = created(signUp(" Ana ", "Ana@Exemplo.com", "Bola#73fim"))

        val account = accounts.byEmail.getValue("ana@exemplo.com")
        assertEquals("Ana", opened.session.accountName)
        assertEquals(account.id, opened.session.accountId)
        assertEquals("ana@exemplo.com", opened.session.accountEmail)
        assertEquals(false, opened.session.isEmailConfirmed, "a conta nasce sem o e-mail confirmado")
        assertEquals(mapOf(opened.token.value to account.id), sessions.open)
    }

    @Test
    fun `asks for the confirmation message of the new account`() {
        val opened = created(signUp("Ana", "ana@exemplo.com", "Bola#73fim"))

        assertEquals(listOf(opened.session.accountId), events.confirmationsRequested)
    }

    @Test
    fun `counts the confirmation message of the sign-up in the limit of the e-mail`() {
        signUp("Ana", " Ana@Exemplo.com", "Bola#73fim")

        assertEquals(mapOf("ana@exemplo.com" to listOf(clock.instant())), confirmationRequests.byEmail)
    }

    @Test
    fun `closes the session that was open in this browser`() {
        val previous = created(signUp("Ana", "ana@exemplo.com", "Bola#73fim"))

        val opened = created(signUp("Bia", "bia@exemplo.com", "Bola#73fim", previous.token))

        assertEquals(setOf(opened.token.value), sessions.open.keys)
    }

    @Test
    fun `reports the problems of every field at once and creates nothing`() {
        val result = signUp("", "ana", "") as AccountCreation.Refused

        assertEquals(
            listOf(
                Violation(AccountField.NAME, ViolationCode.REQUIRED),
                Violation(AccountField.EMAIL, ViolationCode.INCOMPLETE),
                Violation(AccountField.PASSWORD, ViolationCode.REQUIRED),
            ),
            result.violations,
        )
        assertTrue(accounts.byEmail.isEmpty())
        assertTrue(events.confirmationsRequested.isEmpty())
        assertTrue(confirmationRequests.byEmail.isEmpty())
        assertEquals(0, passwordHasher.count, "calcular o resumo é caro; dado ruim não deve chegar lá")
    }

    @Test
    fun `an e-mail that already has an account opens no session and closes none`() {
        val previous = created(signUp("Ana", "ana@exemplo.com", "Bola#73fim"))

        val result = signUp("Outra Ana", "ANA@exemplo.com ", "Aa#73bcdef", previous.token)

        assertEquals(AccountCreation.EmailAlreadyUsed, result)
        assertEquals(setOf(previous.token.value), sessions.open.keys)
        assertEquals(listOf(previous.session.accountId), events.confirmationsRequested, "só o da primeira conta")
        assertEquals(1, confirmationRequests.byEmail.getValue("ana@exemplo.com").size, "só o pedido da primeira conta")
    }

    @Test
    fun `counts each account created and each e-mail already used, once`() {
        signUp("Ana", "ana@exemplo.com", "Bola#73fim")
        signUp("Ana", "ana@exemplo.com", "Bola#73fim")

        assertEquals(listOf(CountedSignUp.CREATED, CountedSignUp.EMAIL_ALREADY_USED), countedSignUps.outcomes)
    }

    @Test
    fun `a field outside the rule is reported even while the network waits, and never counts`() {
        count(CountedSignUp.CREATED, 60)
        countedSignUps.calls.clear()

        assertTrue(signUp("Ana", "ana@exemplo.com", "curta") is AccountCreation.Refused)

        assertEquals(60, countedSignUps.outcomes.size)
        assertEquals(emptyList<String>(), countedSignUps.calls, "nem a espera é lida")
    }

    @Test
    fun `while the network waits, a sign-up costs no calculation, creates nothing and closes nobody`() {
        val previous = created(signUp("Ana", "ana@exemplo.com", "Bola#73fim"))
        count(CountedSignUp.CREATED, 59)
        passwordHasher.count = 0

        listOf("bia@exemplo.com", "ana@exemplo.com").forEach { email ->
            assertMustWait(signUp("Bia", email, "Bola#73fim", previous.token))
        }

        assertEquals(0, passwordHasher.count)
        assertNothingNewAfter(previous)
    }

    @Test
    fun `a sign-up that was being calculated when the limit came creates nothing either`() {
        val previous = created(signUp("Ana", "ana@exemplo.com", "Bola#73fim"))
        count(CountedSignUp.CREATED, 59)
        val name = (PersonName.check("Bia") as Accepted).value

        listOf("bia@exemplo.com", "ana@exemplo.com").forEach { address ->
            val email = (Email.check(address) as Accepted).value
            assertMustWait(concludeSignUp.execute(name, email, PasswordHash("x"), SCHOOL_NETWORK, previous.token))
        }

        assertNothingNewAfter(previous)
    }

    @Test
    fun `the conclusion reads the wait again only after taking the lock of the network`() {
        signUp("Ana", "ana@exemplo.com", "Bola#73fim")

        val reading = listOf("read CREATED", "read EMAIL_ALREADY_USED")
        assertEquals(reading + "lock" + reading, countedSignUps.calls)
    }

    private fun signUp(name: String, email: String, password: String, previousToken: SessionToken? = null) =
        createAccount.execute(name, email, password, SCHOOL_NETWORK, previousToken)

    private fun count(outcome: CountedSignUp, times: Int) =
        repeat(times) { countedSignUps.add(SCHOOL_NETWORK, outcome, clock.instant()) }

    private fun assertMustWait(result: AccountCreation) {
        val wait = result as AccountCreation.MustWait
        assertEquals(SignUpLimit.ACCOUNTS to Duration.ofHours(1), wait.limit to wait.remaining)
    }

    /** Só existe o que o cadastro de [previous] criou. */
    private fun assertNothingNewAfter(previous: OpenedSession) {
        assertEquals(setOf("ana@exemplo.com"), accounts.byEmail.keys)
        assertEquals(setOf(previous.token.value), sessions.open.keys)
        assertEquals(listOf(previous.session.accountId), events.confirmationsRequested)
        assertEquals(setOf("ana@exemplo.com"), confirmationRequests.byEmail.keys)
        assertEquals(1, confirmationRequests.byEmail.values.single().size)
        assertEquals(60, countedSignUps.outcomes.size)
    }

    private fun created(result: AccountCreation) = (result as AccountCreation.Created).openedSession
}
