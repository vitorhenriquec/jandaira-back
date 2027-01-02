package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.SESSION_COOKIE
import jandaira.accounts.application.SessionTokens
import jandaira.accounts.application.Sessions
import jandaira.accounts.createAccount
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.newEmail
import jandaira.accounts.readSession
import jandaira.atOnce
import jandaira.worker.CleanupWorker
import jandaira.worker.ExpiredData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** A sessão parada sai do banco, e a de quem usa a Jandaira fica (AD-26). */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class SessionCleanupTest {
    @Inject
    lateinit var worker: CleanupWorker

    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var expiredData: ExpiredData

    @Inject
    lateinit var sessions: Sessions

    @Inject
    lateinit var sessionTokens: SessionTokens

    @Inject
    lateinit var clock: ManualClock

    private val email = newEmail()
    private val token: String by lazy { createAccount(email = email).then().statusCode(201).extract().cookie(SESSION_COOKIE) }

    @Test
    fun `AD-26 a session opened 30 days ago and used 6 days and 23 hours ago stays open`() {
        token
        clock.advance(Duration.ofDays(23).plusHours(1))
        assertOpen()
        clock.advance(Duration.ofDays(6).plusHours(23))

        worker.cleanExpired()

        assertOpen()
    }

    @Test
    fun `AD-26 a request 59 minutes after the note still counts for the 7 days`() {
        token
        clock.advance(Duration.ofDays(1))
        assertOpen()
        val noted = clock.instant()
        clock.advance(Duration.ofMinutes(59))
        assertOpen()
        assertEquals(noted, lastUse())
        clock.advance(Duration.ofDays(7).minusMinutes(29))

        worker.cleanExpired()

        assertOpen()
    }

    @Test
    fun `AD-26 a session opened 30 days ago and used 8 days ago leaves, and the API answers as if none was open`() {
        token
        clock.advance(Duration.ofDays(22))
        assertOpen()
        clock.advance(Duration.ofDays(8))

        worker.cleanExpired()

        assertEquals(0, accounts.countSessionsOf(email))
        readSession(token).then().statusCode(204)
    }

    @Test
    fun `AD-26 the session stays exactly 7 days and 1 hour after the note, and leaves just after`() {
        token
        clock.advance(Duration.ofDays(7).plusHours(1))
        worker.cleanExpired()
        assertEquals(1, accounts.countSessionsOf(email))

        clock.advance(Duration.ofMillis(1))
        worker.cleanExpired()
        assertEquals(0, accounts.countSessionsOf(email))
    }

    @Test
    fun `AD-26 many requests in the same hour change the last use at most once`() {
        token
        clock.advance(Duration.ofHours(2))

        val changes = countingSessionChanges {
            atOnce(10) { readSession(token).statusCode }.forEach { assertEquals(200, it) }
            clock.advance(Duration.ofMinutes(59))
            assertOpen()
        }

        assertEquals(1, changes)
    }

    @Test
    fun `AD-26 notes that arrive together, each with its moment, change the last use once`() {
        val tokenHash = sessionTokens.hash(SessionToken(token))
        clock.advance(Duration.ofHours(2))
        val now = clock.instant()

        val changes = countingSessionChanges { atOnce(10) { sessions.noteUse(tokenHash, now.plusMillis(it.toLong())) } }

        assertEquals(1, changes)
    }

    private fun assertOpen() {
        readSession(token).then().statusCode(200)
    }

    private fun lastUse(): Instant = expiredData.lastUseOf(email)

    /** Um gatilho só do teste conta cada mudança gravada na tabela de sessões. */
    private fun countingSessionChanges(action: () -> Unit): Int {
        expiredData.execute(
            """
            CREATE SEQUENCE accounts.session_changes MINVALUE 0 START 0;
            SELECT nextval('accounts.session_changes');
            CREATE FUNCTION accounts.count_change() RETURNS trigger LANGUAGE plpgsql
            AS 'BEGIN PERFORM nextval(''accounts.session_changes''); RETURN NULL; END';
            CREATE TRIGGER count_change AFTER UPDATE ON accounts.sessions FOR EACH ROW EXECUTE FUNCTION accounts.count_change()
            """,
        )
        try {
            action()
            return expiredData.sessionChanges()
        } finally {
            expiredData.execute("DROP FUNCTION accounts.count_change() CASCADE; DROP SEQUENCE accounts.session_changes")
        }
    }
}
