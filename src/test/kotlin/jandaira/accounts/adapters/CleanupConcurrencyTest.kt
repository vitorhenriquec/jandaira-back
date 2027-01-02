package jandaira.accounts.adapters

import io.quarkus.arc.All
import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.application.ConcludePasswordChange
import jandaira.accounts.application.CountPasswordCheck
import jandaira.accounts.application.PasswordChange
import jandaira.accounts.application.PasswordCheck
import jandaira.accounts.application.PasswordResetRequests
import jandaira.accounts.application.ResetPermissions
import jandaira.accounts.application.SCHOOL_NETWORK
import jandaira.accounts.createAccount
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.ResetPermissionHash
import jandaira.accounts.newEmail
import jandaira.accounts.newNetwork
import jandaira.accounts.readSession
import jandaira.accounts.signIn
import jandaira.atOnce
import jandaira.logWhile
import jandaira.worker.Cleanup
import jandaira.worker.CleanupAtStart
import jandaira.worker.CleanupWorker
import jandaira.worker.ExpiredData
import org.hamcrest.Matchers.oneOf
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

private const val FAILED_SIGN_INS = "accounts.failed_sign_ins"
private const val COUNTED_SIGN_UPS = "accounts.counted_sign_ups"
private const val RESET_REQUESTS = "accounts.password_reset_requests"

/** A limpeza ao lado de outra limpeza, de quem usa a Jandaira e de um banco que recusa. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class CleanupConcurrencyTest {
    @Inject
    lateinit var worker: CleanupWorker

    @Inject
    @All
    lateinit var cleanups: MutableList<Cleanup>

    @Inject
    lateinit var failedSignIns: FailedSignInCleanup

    @Inject
    lateinit var expiredData: ExpiredData

    @Inject
    lateinit var cleanupAtStart: CleanupAtStart

    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var requests: PasswordResetRequests

    @Inject
    lateinit var permissions: ResetPermissions

    @Inject
    lateinit var countPasswordCheck: CountPasswordCheck

    @Inject
    lateinit var concludePasswordChange: ConcludePasswordChange

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var hmac: AccountHmac

    private val expired get() = clock.instant() - Duration.ofHours(25)

    @BeforeEach
    fun waitForTheCleanupAtStart() = cleanupAtStart.await()

    @AfterEach
    fun forgetTestRows() {
        accounts.executeAsTheApi("DELETE FROM events.outbox WHERE type = 'test.cleanup'")
        listOf(RESET_REQUESTS, FAILED_SIGN_INS).forEach {
            accounts.executeAsTheApi("DELETE FROM $it WHERE email_hmac = 'outra pessoa'")
        }
    }

    @Test
    fun `AD-19 cleaning again changes nothing, and two workers together clean each row once`() {
        worker.cleanExpired()
        repeat(5) {
            val rows = expiredData.failedSignIns(1_200, "email".toByteArray(), expired)
            expiredData.resetRequestWithPendingNotice(expired)

            val cleaned = atOnce(2) { cleanups.sumOf { it.run(clock.instant()) } }

            // Uma linha que os dois quiseram no mesmo instante fica com um deles; nenhuma conta duas vezes.
            assertEquals(1_201, cleaned.sum(), "$cleaned")
            assertEquals(emptyList<UUID>(), expiredData.remaining(FAILED_SIGN_INS, rows))
            assertEquals(0, cleanups.sumOf { it.run(clock.instant()) })
        }
    }

    @Test
    fun `AD-27 a locked row does not hold the cleanup, and leaves in the next round`() {
        val ids = List(3) { expiredData.failedSignIn(expired) }
        val locked = ids[1]

        expiredData.locking(FAILED_SIGN_INS, locked) {
            CompletableFuture.supplyAsync { failedSignIns.run(clock.instant()) }.get(10, TimeUnit.SECONDS)
            assertEquals(listOf(locked), expiredData.remaining(FAILED_SIGN_INS, ids))
        }

        worker.cleanExpired()
        assertEquals(emptyList<UUID>(), expiredData.remaining(FAILED_SIGN_INS, ids))
    }

    @Test
    fun `AD-34, AD-27 when the database refuses one type the others leave, it leaves in the next round, and the log is clean`() {
        val email = newEmail()
        val session = createAccount(email = email).then().statusCode(201).extract().cookie(SESSION_COOKIE)
        clock.advance(Duration.ofDays(8))
        // O que o cadastro deixou para trás já venceu: sai antes, para as quantidades serem só as daqui.
        (cleanups - cleanups.single { it is SessionCleanup }).forEach { it.run(clock.instant()) }
        val refused = List(2) { expiredData.countedSignUp(expired) }
        val others = mapOf(
            FAILED_SIGN_INS to expiredData.failedSignIns(3, hmac.of(email), expired),
            "accounts.confirmation_requests" to listOf(expiredData.confirmationRequest(expired)),
            RESET_REQUESTS to listOf(expiredData.resetRequest(expired)),
            "events.outbox" to listOf(expiredData.event(expired, clock.instant() - Duration.ofDays(15))),
        )
        val pending = expiredData.resetRequestWithPendingNotice(expired)

        val log = logWhile {
            expiredData.refusingToDeleteFrom(COUNTED_SIGN_UPS) { worker.cleanExpired() }

            assertEquals(refused, expiredData.remaining(COUNTED_SIGN_UPS, refused))
            others.forEach { (table, ids) -> assertEquals(emptyList<UUID>(), expiredData.remaining(table, ids), table) }
            assertEquals(0, accounts.countSessionsOf(email))
            assertEquals(0, expiredData.hmacsOf(pending))
            worker.cleanExpired()
        }

        assertEquals(emptyList<UUID>(), expiredData.remaining(COUNTED_SIGN_UPS, refused))
        assertTrue(Regex("""A limpeza de cadastros contados falhou \([\w.]+\)""").containsMatchIn(log), log)
        listOf("entradas erradas: 3", "pedidos de código: 1", "HMACs de aviso pendente: 1", "cadastros contados: 2")
            .forEach { assertTrue(log.contains("Limpeza de $it "), log) }
        val hex = HexFormat.of()
        val secrets = (others.values.flatten() + refused + pending).map(UUID::toString) +
            listOf(email, session, hex.formatHex(hmac.of(email)), hex.formatHex("rede".toByteArray()))
        secrets.forEach { assertFalse(log.contains(it), log) }
        listOf("select ", "update ", "delete from").forEach { assertFalse(log.lowercase().contains(it), log) }
    }

    @Test
    fun `AD-27 sign-ins and password changes of the same e-mail never fail during the cleanup`() {
        worker.cleanExpired()
        // Com muitas linhas de outras pessoas, quem usa a Jandaira percorre o índice, e a limpeza, a tabela, em outra
        // ordem: se ela esperasse por travas, as duas se prenderiam.
        val farAway = clock.instant() + Duration.ofDays(365)
        expiredData.resetRequests(20_000, "outra pessoa".toByteArray(), null, farAway)
        expiredData.failedSignIns(20_000, "outra pessoa".toByteArray(), farAway)
        repeat(40) {
            val person = personWithExpiredRows()

            atOnce(6) { index ->
                when (index) {
                    0, 1 -> cleanups.forEach { it.run(clock.instant()) }
                    2 -> assertEquals(PasswordCheck.Right, countPasswordCheck.execute(person.email, SCHOOL_NETWORK, person.password))
                    3 -> assertEquals(
                        PasswordChange.Changed,
                        concludePasswordChange.execute(person.permission, person.account, person.password),
                    )
                    4 -> readSession(person.session).then().statusCode(oneOf(200, 204))
                    else -> signIn(person.email, address = newNetwork()).then().statusCode(201)
                }
            }
        }
    }

    private class Person(
        val email: String,
        val account: AccountId,
        val password: PasswordHash,
        val session: String,
        val permission: ResetPermissionHash,
    )

    /** Uma pessoa com a conta aberta e a permissão de trocar a senha, e com muitas linhas vencidas do mesmo e-mail. */
    private fun personWithExpiredRows(): Person {
        val email = newEmail()
        val session = createAccount(email = email).then().statusCode(201).extract().cookie(SESSION_COOKIE)
        clock.advance(Duration.ofDays(6))
        val account = accounts.accountIdOf(email)
        expiredData.failedSignIns(400, hmac.of(email), expired)
        expiredData.idleSessions(account, 50, clock.instant() - Duration.ofDays(8))
        expiredData.resetRequests(400, hmac.of(email), account, expired)
        expiredData.execute("ANALYZE $RESET_REQUESTS, $FAILED_SIGN_INS")
        val request = requests.add(email, SCHOOL_NETWORK, AccountId(UUID.fromString(account)), clock.instant())
        val permission = permissions.hash(permissions.generate())
        requests.grantPermission(request, permission, clock.instant() + Duration.ofMinutes(15))
        return Person(
            email, AccountId(UUID.fromString(account)), PasswordHash(accounts.passwordHashOf(email)), session, permission,
        )
    }
}
