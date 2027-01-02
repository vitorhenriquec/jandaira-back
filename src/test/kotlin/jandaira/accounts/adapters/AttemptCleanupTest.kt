package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.application.PasswordResetRequests
import jandaira.accounts.application.SCHOOL_NETWORK
import jandaira.accounts.changePasswordByCode
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.createAccount
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.requestPasswordResetCode
import jandaira.accounts.signIn
import jandaira.accounts.wholeAnswer
import jandaira.events.EventsDatabase
import jandaira.eventually
import jandaira.worker.CleanupWorker
import jandaira.worker.ExpiredData
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

private const val RESET_REQUESTS = "accounts.password_reset_requests"

/** As contagens de tentativas e os pedidos de código saem depois de 24 horas, sem encurtar nenhum limite (AD-27, AD-31). */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class AttemptCleanupTest {
    @Inject
    lateinit var worker: CleanupWorker

    @Inject
    lateinit var expiredData: ExpiredData

    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var requests: PasswordResetRequests

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    private val mailbox = Mailbox()
    private val steps by lazy { PasswordResetSteps(accounts, hmac) }
    private val email = newEmail()

    @AfterEach
    fun acceptEmailsAgain() = mailbox.refuseRecipients(false)

    @Test
    fun `AD-27 wrong passwords and counted sign-ups leave after 24 hours, and not before`() {
        assertLeavesAfterADay("accounts.failed_sign_ins", expiredData::failedSignIn)
        assertLeavesAfterADay("accounts.counted_sign_ups", expiredData::countedSignUp)
    }

    @Test
    fun `AD-31 requests of a confirmation and of a code, with and without an account, leave after 24 hours`() {
        val account = accounts.insertAccount("Ana", email)

        assertLeavesAfterADay("accounts.confirmation_requests", expiredData::confirmationRequest)
        assertLeavesAfterADay(RESET_REQUESTS) { expiredData.resetRequest(it) }
        assertLeavesAfterADay(RESET_REQUESTS) { expiredData.resetRequest(it, account) }
    }

    @Test
    fun `AD-31, AD-27 a notice pending for 2 days keeps the request without the HMACs, goes out once, and then it leaves`() {
        createAccount(email = email).then().statusCode(201)
        val permission = steps.permissionFor(email)
        val request = steps.requestsOf(email).single().id
        val changedAt = clock.instant()
        mailbox.refuseRecipients(true)
        changePasswordByCode("Nuvem#82kt", permission).then().statusCode(204)
        clock.advance(Duration.ofDays(2))

        worker.cleanExpired()

        assertEquals(listOf(request), expiredData.remaining(RESET_REQUESTS, listOf(request)))
        assertEquals(0, expiredData.hmacsOf(request))
        assertSameAnswerToAnyCode(email, newEmail())

        mailbox.refuseRecipients(false)
        eventually("sair o aviso") { events.eventsAbout(request).single { it.type == PASSWORD_CHANGED }.handledAt }
        val notice = mailbox.allWith(PASSWORD_CHANGED_SUBJECT, email).single()
        assertTrue(notice.text.contains(brasiliaMoment(changedAt)), notice.text)

        worker.cleanExpired()
        assertEquals(emptyList<UUID>(), expiredData.remaining(RESET_REQUESTS, listOf(request)))
    }

    @Test
    fun `AD-27 the HMACs of a pending notice stay for 24 hours, and not after`() {
        val (kept, cleaned) = listOf(Duration.ofHours(24), Duration.ofHours(24).plusMinutes(1))
            .map { expiredData.resetRequestWithPendingNotice(clock.instant() - it) }

        worker.cleanExpired()

        assertEquals(listOf(3, 0), listOf(kept, cleaned).map(expiredData::hmacsOf))
    }

    @Test
    fun `AD-27, AD-31 a notice pending for an hour keeps the HMACs and still counts for the limits`() {
        val changed = expiredData.resetRequestWithPendingNotice(clock.instant())
        useHmacOf(changed)
        clock.advance(Duration.ofHours(1))
        repeat(9) { requests.add(email, SCHOOL_NETWORK, null, clock.instant()) }
        clock.advance(Duration.ofHours(1))

        worker.cleanExpired()

        assertEquals(3, expiredData.hmacsOf(changed))
        // Os 10 do dia, contados a partir da troca: sem ela, seriam 9, e o pedido passaria.
        requestPasswordResetCode(email).then().statusCode(429).header("Retry-After", "${22 * 3600}")
    }

    @Test
    fun `AD-31 ten requests in the day, the first 23 hours ago, still refuse another after the cleanup`() {
        repeat(10) {
            requestPasswordResetCode(email).then().statusCode(202)
            clock.advance(Duration.ofMinutes(15))
        }
        clock.advance(Duration.ofHours(23).minusMinutes(150))

        worker.cleanExpired()

        requestPasswordResetCode(email).then().statusCode(429).header("Retry-After", "3600")
    }

    @Test
    fun `AD-31 a code typed after its request was deleted gets the answer of an expired code`() {
        createAccount(email = email).then().statusCode(201)
        val code = steps.requestAndReceiveCode(email)
        clock.advance(Duration.ofMinutes(16))
        val expired = checkPasswordResetCode(email, code)
        clock.advance(Duration.ofDays(1))

        worker.cleanExpired()

        assertTrue(steps.requestsOf(email).isEmpty())
        val deleted = checkPasswordResetCode(email, code)
        deleted.then().statusCode(410)
        assertEquals(wholeAnswer(expired), wholeAnswer(deleted))
    }

    @Test
    fun `AD-27 a password attacked 100 times stays refused after the cleanup`() {
        createAccount(email = email).then().statusCode(201)
        accounts.executeAsTheApi("UPDATE accounts.accounts SET failed_password_checks = 100 WHERE email = '$email'")
        clock.advance(Duration.ofDays(2))

        worker.cleanExpired()

        assertEquals(100, accounts.failedPasswordChecksOf(email))
        signIn(email, address = newNetwork()).then().statusCode(401)
    }

    private fun assertLeavesAfterADay(table: String, insert: (Instant) -> UUID) {
        val day = Duration.ofHours(24)
        val (recent, exact, expired) = listOf(day.minusMinutes(1), day, day.plusMinutes(1)).map { insert(clock.instant() - it) }

        worker.cleanExpired()

        assertEquals(listOf(recent, exact), expiredData.remaining(table, listOf(recent, exact, expired)), table)
    }

    private fun assertSameAnswerToAnyCode(vararg emails: String) {
        val (first, second) = emails.map { checkPasswordResetCode(it, NEVER_THE_CODE) }
        first.then().statusCode(410)
        assertEquals(wholeAnswer(first), wholeAnswer(second))
    }

    /** O pedido passa a ser do [email], como se ele o tivesse feito. */
    private fun useHmacOf(request: UUID) = accounts.executeAsTheApi(
        "UPDATE $RESET_REQUESTS SET email_hmac = '\\x${hmac.of(email).toHexString()}' WHERE id = '$request'",
    )
}
