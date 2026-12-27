package jandaira.accounts.adapters

import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.TestProfile
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.application.SendPasswordResetCode
import jandaira.accounts.changePasswordByCode
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.requestPasswordResetCode
import jandaira.atOnce
import jandaira.events.EventsDatabase
import jandaira.events.adapters.ApiOnly
import jandaira.events.application.HandlePendingEvents
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** O que acontece entre a troca da senha e o envio do aviso: o worker está parado, e só o teste envia. */
@QuarkusTest
@TestProfile(ApiOnly::class)
class PendingPasswordChangeNoticeTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    @Inject
    lateinit var sendPasswordResetCode: SendPasswordResetCode

    @Inject
    lateinit var handlePendingEvents: HandlePendingEvents

    private val mailbox = Mailbox()
    private val steps by lazy { PasswordResetSteps(accounts, hmac) }
    private val email = newEmail()

    @Test
    fun `E01-REQ-44 two changes before the first notice goes out send two messages, each with its own moment`() {
        createAccount(email = email).then().statusCode(201)
        val first = changePassword("Nuvem#82kt")
        clock.advance(Duration.ofMinutes(7))
        val second = changePassword("Bruxo#94kt")
        clock.advance(Duration.ofMinutes(7))

        turnTheWorkerOn()

        val texts = notices().map { it.text }
        assertEquals(2, texts.size)
        listOf(first, second).forEach { changedAt ->
            assertEquals(1, texts.count { it.contains(brasiliaMoment(changedAt)) }, "$texts")
        }
    }

    @Test
    fun `AD-34 an account deleted before the sending gets nothing, and the event does not come back`() {
        createAccount(email = email).then().statusCode(201)
        changePassword("Nuvem#82kt")
        val request = steps.requestsOf(email).single().id
        accounts.executeAsTheApi("DELETE FROM accounts.accounts WHERE email = '$email'")
        assertTrue(steps.requestsOf(email).isEmpty(), "o pedido some com a conta")

        turnTheWorkerOn()

        assertNotNull(changeEventOf(request).handledAt)
        assertEquals(0, notices().size)
    }

    /** Troca a senha com um código novo e devolve a hora da troca. O aviso fica na outbox. */
    private fun changePassword(password: String): Instant {
        requestPasswordResetCode(email).then().statusCode(202)
        val request = steps.requestsOf(email).last().id
        asTheWorker { sendPasswordResetCode.execute(request) }
        val code = mailbox.resetMessages(email).last().resetCode
        val permission = steps.permissionOf(checkPasswordResetCode(email, code))
        changePasswordByCode(password, permission).then().statusCode(204)
        return clock.instant()
    }

    private fun turnTheWorkerOn() = asTheWorker {
        do {
            val round = handlePendingEvents.execute()
        } while (round.claimed > 0)
    }

    // Na linha do teste, o contexto de pedido fica aberto, e o Hibernate devolveria a linha antiga, sem a troca.
    private fun asTheWorker(action: () -> Unit) {
        atOnce(1) { action() }
    }

    private fun changeEventOf(request: UUID) = events.eventsAbout(request).single { it.type == PASSWORD_CHANGED }

    private fun notices() = mailbox.allWith(PASSWORD_CHANGED_SUBJECT, email)
}
