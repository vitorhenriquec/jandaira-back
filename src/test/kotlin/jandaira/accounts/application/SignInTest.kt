package jandaira.accounts.application

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class SignInTest {
    private val accounts = InMemoryAccounts()
    private val sessions = InMemorySessions()
    private val passwordHasher = CountingPasswordHasher()
    private val openSession = OpenSession(sessions, NumberedSessionTokens())
    private val createAccount = CreateAccount(accounts, passwordHasher, openSession)
    private val signIn = SignIn(accounts, passwordHasher, openSession)

    @BeforeEach
    fun `Ana and Bia have accounts, and no session is open`() {
        createAccount.execute("Ana", "ana@exemplo.com", "Bola#73fim", null)
        createAccount.execute("Bia", "bia@exemplo.com", "Aa#73bcdef", null)
        sessions.open.clear()
        passwordHasher.count = 0
    }

    @Test
    fun `opens the account whose e-mail and password match`() {
        val opened = signIn.execute(" ANA@exemplo.com ", "Bola#73fim", null)

        val ana = accounts.byEmail.getValue("ana@exemplo.com")
        assertEquals(ana.id, opened?.session?.accountId)
        assertEquals("Ana", opened?.session?.accountName)
        assertEquals(mapOf(opened?.token?.value to ana.id), sessions.open)
        assertEquals(1, passwordHasher.count)
    }

    @Test
    fun `every refusal costs one calculation, opens nothing and closes nobody`() {
        val open = checkNotNull(signIn.execute("ana@exemplo.com", "Bola#73fim", null))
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
            assertNull(signIn.execute(email, password, open.token), "$email $password")
            assertEquals(1, passwordHasher.count, "$email $password")
            assertEquals(setOf(open.token.value), sessions.open.keys)
        }
    }

    @Test
    fun `the decoy never opens an account, even if a password matched it`() {
        assertNull(signIn.execute("ninguem@exemplo.com", "ninguém".reversed(), null))
        assertEquals(emptySet<String>(), sessions.open.keys)
    }

    @Test
    fun `closes the session that was open in this browser and keeps the others`() {
        val inThisBrowser = checkNotNull(signIn.execute("ana@exemplo.com", "Bola#73fim", null))
        val inAnother = checkNotNull(signIn.execute("ana@exemplo.com", "Bola#73fim", null))

        val bia = checkNotNull(signIn.execute("bia@exemplo.com", "Aa#73bcdef", inThisBrowser.token))

        assertEquals(setOf(inAnother.token.value, bia.token.value), sessions.open.keys)
    }
}
