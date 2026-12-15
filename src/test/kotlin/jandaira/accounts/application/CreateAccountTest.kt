package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.Violation
import jandaira.accounts.domain.ViolationCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CreateAccountTest {
    private val accounts = InMemoryAccounts()
    private val sessions = InMemorySessions()
    private val passwordHasher = CountingPasswordHasher()
    private val events = InMemoryAccountEvents()
    private val confirmationRequests = InMemoryConfirmationRequests()
    private val clock = ManualClock()
    private val createAccount = CreateAccount(
        accounts, passwordHasher, OpenSession(sessions, NumberedSessionTokens()), events, confirmationRequests, clock,
    )

    @Test
    fun `creates the account and opens its session`() {
        val opened = created(createAccount.execute(" Ana ", "Ana@Exemplo.com", "Bola#73fim", null))

        val account = accounts.byEmail.getValue("ana@exemplo.com")
        assertEquals("Ana", opened.session.accountName)
        assertEquals(account.id, opened.session.accountId)
        assertEquals("ana@exemplo.com", opened.session.accountEmail)
        assertEquals(false, opened.session.isEmailConfirmed, "a conta nasce sem o e-mail confirmado")
        assertEquals(mapOf(opened.token.value to account.id), sessions.open)
    }

    @Test
    fun `asks for the confirmation message of the new account`() {
        val opened = created(createAccount.execute("Ana", "ana@exemplo.com", "Bola#73fim", null))

        assertEquals(listOf(opened.session.accountId), events.confirmationsRequested)
    }

    @Test
    fun `counts the confirmation message of the sign-up in the limit of the e-mail`() {
        createAccount.execute("Ana", " Ana@Exemplo.com", "Bola#73fim", null)

        assertEquals(mapOf("ana@exemplo.com" to listOf(clock.instant())), confirmationRequests.byEmail)
    }

    @Test
    fun `closes the session that was open in this browser`() {
        val previous = created(createAccount.execute("Ana", "ana@exemplo.com", "Bola#73fim", null))

        val opened = created(createAccount.execute("Bia", "bia@exemplo.com", "Bola#73fim", previous.token))

        assertEquals(setOf(opened.token.value), sessions.open.keys)
    }

    @Test
    fun `reports the problems of every field at once and creates nothing`() {
        val result = createAccount.execute("", "ana", "", null) as AccountCreation.Refused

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
        val previous = created(createAccount.execute("Ana", "ana@exemplo.com", "Bola#73fim", null))

        val result = createAccount.execute("Outra Ana", "ANA@exemplo.com ", "Aa#73bcdef", previous.token)

        assertEquals(AccountCreation.EmailAlreadyUsed, result)
        assertEquals(setOf(previous.token.value), sessions.open.keys)
        assertEquals(listOf(previous.session.accountId), events.confirmationsRequested, "só o da primeira conta")
        assertEquals(1, confirmationRequests.byEmail.getValue("ana@exemplo.com").size, "só o pedido da primeira conta")
    }

    private fun created(result: AccountCreation) = (result as AccountCreation.Created).openedSession
}
