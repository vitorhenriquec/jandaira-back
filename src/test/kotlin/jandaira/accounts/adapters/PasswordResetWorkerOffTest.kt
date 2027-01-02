package jandaira.accounts.adapters

import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.TestProfile
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.application.SendPasswordResetCode
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.requestPasswordResetCode
import jandaira.accounts.wholeAnswer
import jandaira.events.adapters.ApiOnly
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration

/** Os erros no código enquanto a mensagem não sai: o worker está parado, e só o teste envia. */
@QuarkusTest
@TestProfile(ApiOnly::class)
class PasswordResetWorkerOffTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    @Inject
    lateinit var sendPasswordResetCode: SendPasswordResetCode

    private val steps by lazy { PasswordResetSteps(accounts, hmac) }

    @Test
    fun `E01-REQ-41 the same sequence gets the same answers with and without an account, with the worker off`() {
        val known = newAccountEmail()

        val withAccount = PasswordResetSequence(clock).run(known)
        val withoutAccount = PasswordResetSequence(clock).run(newEmail())

        assertEquals(PasswordResetSequence.EXPECTED, withAccount.map(PasswordResetSequence::summaryOf))
        assertEquals(withAccount.map(::wholeAnswer), withoutAccount.map(::wholeAnswer))
        steps.requestsOf(known).forEach { assertNull(it.sentAt) }
    }

    @Test
    fun `E01-REQ-40 while the new message is not sent, the errors also end the previous code`() {
        val email = newAccountEmail()
        val previous = requestAndSend(email)
        repeat(3) { fail(email).then().statusCode(422) }
        clock.advance(Duration.ofMinutes(1))
        requestPasswordResetCode(email).then().statusCode(202)

        assertEquals(listOf("422 4", "422 3"), List(2) { PasswordResetSequence.summaryOf(fail(email)) })

        assertEquals(listOf(5, 2), steps.requestsOf(email).map { it.failedAttempts })
        checkPasswordResetCode(email, previous).then().statusCode(410)
    }

    @Test
    fun `E01-REQ-40 with less than 5 errors, the previous code is still accepted while the new message is not sent`() {
        val email = newAccountEmail()
        val previous = requestAndSend(email)
        repeat(3) { fail(email) }
        clock.advance(Duration.ofMinutes(1))
        requestPasswordResetCode(email).then().statusCode(202)
        fail(email)

        checkPasswordResetCode(email, previous).then().statusCode(204)
    }

    private fun newAccountEmail(): String = newEmail().also { createAccount(email = it).then().statusCode(201) }

    /** Pede o código, envia a mensagem no lugar do worker e devolve o código dela. */
    private fun requestAndSend(email: String): String {
        requestPasswordResetCode(email).then().statusCode(202)
        sendPasswordResetCode.execute(steps.requestsOf(email).single().id)
        return Mailbox().resetMessages(email).single().resetCode
    }

    private fun fail(email: String) = checkPasswordResetCode(email, NEVER_THE_CODE)
}
