package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.response.Response
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.VALID_PASSWORD
import jandaira.accounts.application.CountPasswordCheck
import jandaira.accounts.application.PasswordCheck
import jandaira.accounts.changePasswordByCode
import jandaira.accounts.changeRole
import jandaira.accounts.createAccount
import jandaira.accounts.createAdministrator
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.readSession
import jandaira.accounts.signIn
import jandaira.accounts.wholeAnswer
import jandaira.atOnce
import org.hamcrest.Matchers.equalTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration

private const val WRONG_PASSWORD = "Bola#73fin"
private const val NEW_PASSWORD = "Nuvem#82kt"

/** Com 100 senhas erradas seguidas, de qualquer rede, a senha da conta deixa de valer (AD-27). */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class AttackedPasswordApiTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    @Inject
    lateinit var countPasswordCheck: CountPasswordCheck

    private val school = newNetwork()
    private val ana = newEmail()

    /** A sessão que o cadastro abriu, no celular de Ana. */
    private val phone: String by lazy { createAccount(email = ana).then().statusCode(201).extract().cookie(SESSION_COOKIE) }

    @Test
    fun `AD-27 after 100 wrong passwords the right one is refused, and the open session stays open`() {
        phone
        failFromManyNetworks(ana, 100)

        assertRefused(signIn(ana, address = newNetwork()))

        assertEquals(1, accounts.countSessionsOf(ana))
        readSession(phone).then().statusCode(200)
    }

    @Test
    fun `AD-27 after 99 wrong passwords the right one signs in, and the count starts again`() {
        phone
        repeat(2) {
            failFromManyNetworks(ana, 99)
            signIn(ana, address = newNetwork()).then().statusCode(201)
            assertEquals(0, accounts.failedPasswordChecksOf(ana))
        }
    }

    @Test
    fun `AD-27 the count has no deadline, and does not depend on the records of the attempts`() {
        phone
        failFromManyNetworks(ana, 50)
        clock.advance(Duration.ofDays(30))
        accounts.executeAsTheApi("DELETE FROM accounts.failed_sign_ins")
        failFromManyNetworks(ana, 50)

        assertRefused(signIn(ana, address = newNetwork()))
    }

    @Test
    fun `AD-27 wrong passwords during the wait do not count`() {
        failUntilTheSchoolWaits()

        repeat(10) { signIn(ana, WRONG_PASSWORD, address = school).then().statusCode(429) }

        assertEquals(99, accounts.failedPasswordChecksOf(ana))
        signIn(ana, address = newNetwork()).then().statusCode(201)
    }

    @Test
    fun `AD-27 the right password during the wait does not start the count again`() {
        failUntilTheSchoolWaits()

        signIn(ana, address = school).then().statusCode(429)

        assertEquals(99, accounts.failedPasswordChecksOf(ana))
        failFromManyNetworks(ana, 1)
        assertRefused(signIn(ana, address = newNetwork()))
    }

    @Test
    fun `AD-27 a wrong password in the role screen is the hundredth, and both screens refuse the right one`() {
        val administrator = createAdministrator(accounts, ana)
        val reviewer = newEmail()
        val id = accounts.insertAccount("Élisa Nunes", reviewer, emailConfirmedAt = clock.instant())
        val change = { password: String -> changeRole(administrator, id, "ADMINISTRATOR", null, password, newNetwork()) }
        failFromManyNetworks(ana, 99)
        val wrong = change(WRONG_PASSWORD)

        val right = change(VALID_PASSWORD)

        right.then().statusCode(422)
            .body("errors", equalTo(listOf(mapOf("field" to "password", "code" to "WRONG"))))
        assertEquals(wholeAnswer(wrong), wholeAnswer(right))
        assertRefused(signIn(ana, address = newNetwork()))
        assertNull(accounts.roleOf(reviewer))
        readSession(administrator).then().statusCode(200).body("administrator", equalTo(true))
    }

    @Test
    fun `AD-27 20 wrong passwords at the same time all count, and the right one is refused after them`() {
        phone
        failFromManyNetworks(ana, 99)

        failFromManyNetworks(ana, 20)

        assertEquals(119, accounts.failedPasswordChecksOf(ana))
        assertRefused(signIn(ana, address = newNetwork()))
    }

    @Test
    fun `AD-27 the hundredth wrong password and the right one at the same time - the first one decides`() {
        phone
        repeat(30) {
            accounts.executeAsTheApi("UPDATE accounts.accounts SET failed_password_checks = 99 WHERE email = '$ana'")

            val (wrong, right) = atOnce(2) { index ->
                signIn(ana, if (index == 0) WRONG_PASSWORD else VALID_PASSWORD, address = newNetwork()).statusCode
            }

            assertEquals(401, wrong)
            // A certa, quando recusada, também soma: 99, a errada e ela.
            val expectedCount = if (right == 201) 1 else 101
            assertEquals(expectedCount, accounts.failedPasswordChecksOf(ana), "a certa recebeu $right")
        }
    }

    @Test
    fun `E01-REQ-06 the right password, a wrong one and an e-mail without an account get the same answer`() {
        phone
        failFromManyNetworks(ana, 100)

        val right = signIn(ana, address = newNetwork())
        val wrong = signIn(ana, WRONG_PASSWORD, address = newNetwork())
        val unknown = signIn(newEmail(), address = newNetwork())

        assertRefused(right)
        assertEquals(wholeAnswer(wrong), wholeAnswer(right))
        assertEquals(wholeAnswer(unknown), wholeAnswer(right))
    }

    @Test
    fun `E01-REQ-06 the right password that no longer works counts for the wait, like a wrong one`() {
        phone
        failFromManyNetworks(ana, 100)

        repeat(5) { assertRefused(signIn(ana, address = school)) }

        signIn(ana, address = school).then().statusCode(429).header("Retry-After", "900")
    }

    @Test
    fun `AD-31 a new password by the code works, starts the count from zero, and the old one stays refused`() {
        phone
        failFromManyNetworks(ana, 100)
        assertEquals(100, accounts.failedPasswordChecksOf(ana))
        val permission = PasswordResetSteps(accounts, hmac).permissionFor(ana)

        changePasswordByCode(NEW_PASSWORD, permission).then().statusCode(204)

        assertEquals(0, accounts.failedPasswordChecksOf(ana))
        assertRefused(signIn(ana, address = newNetwork()))
        failFromManyNetworks(ana, 98)
        signIn(ana, NEW_PASSWORD, address = newNetwork()).then().statusCode(201)
    }

    /** Como a senha trocada enquanto a antiga ainda era calculada: a API não deixa um teste parar nesse ponto. */
    @Test
    fun `AD-31 only the password the account has now is accepted`() {
        phone
        val current = PasswordHash(accounts.passwordHashOf(ana))
        val network = ClientNetwork(byteArrayOf(10, 0, 0, 1))

        assertEquals(PasswordCheck.Wrong, countPasswordCheck.execute(ana, network, PasswordHash("a de antes")))
        assertEquals(1, accounts.failedPasswordChecksOf(ana))

        assertEquals(PasswordCheck.Right, countPasswordCheck.execute(ana, network, current))
        assertEquals(0, accounts.failedPasswordChecksOf(ana))
    }

    /** Nada da contagem fica na memória da API: com os 99 já no banco, como depois de reiniciar, falta só um. */
    @Test
    fun `AD-27 the count is the one in the database`() {
        phone
        accounts.executeAsTheApi("UPDATE accounts.accounts SET failed_password_checks = 99 WHERE email = '$ana'")

        failFromManyNetworks(ana, 1)

        assertRefused(signIn(ana, address = newNetwork()))
    }

    /** Ana chega a 99 erros, e os 5 últimos, na escola, põem a rede dela em espera. */
    private fun failUntilTheSchoolWaits() {
        phone
        failFromManyNetworks(ana, 94)
        repeat(5) { assertRefused(signIn(ana, WRONG_PASSWORD, address = school)) }
    }

    /** Cada erro sai de uma rede, para nenhum limite de espera o barrar. */
    private fun failFromManyNetworks(email: String, times: Int) =
        atOnce(times) { signIn(email, WRONG_PASSWORD, address = newNetwork()) }.forEach(::assertRefused)

    private fun assertRefused(response: Response) {
        response.then().statusCode(401)
        assertFalse(response.headers.hasHeaderWithName("Set-Cookie"))
    }
}
