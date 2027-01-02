package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class SessionUseTest {
    private val clock = ManualClock()
    private val sessions = InMemorySessions()
    private val token = SessionToken("aberta")
    private val session =
        Session(AccountId(UUID.randomUUID()), "Ana", "ana@exemplo.com", isEmailConfirmed = true, lastUsedAt = clock.instant())
    private val readSession = ReadSession(OneSession(token, session, sessions), NumberedSessionTokens(), clock)

    @Test
    fun `AD-26 opening a session notes the time of the clock`() {
        val opened = OpenSession(sessions, NumberedSessionTokens(), clock).execute(session, null)

        assertEquals(listOf(opened.token.value to clock.instant()), sessions.uses)
    }

    @Test
    fun `AD-26 reading a session notes the use only an hour after the last note`() {
        clock.advance(Duration.ofHours(1).minusMillis(1))
        assertSame(session, readSession.execute(token))
        assertEquals(emptyList<Any>(), sessions.uses)

        clock.advance(Duration.ofMillis(1))
        assertSame(session, readSession.execute(token))
        assertEquals(listOf(token.value to clock.instant()), sessions.uses)
    }

    @Test
    fun `a session that does not exist notes nothing`() {
        clock.advance(Duration.ofDays(1))

        assertNull(readSession.execute(SessionToken("outra")))
        assertEquals(emptyList<Any>(), sessions.uses)
    }
}
