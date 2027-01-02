package jandaira.accounts.application

import jandaira.accounts.domain.ConfirmationToken
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class ConfirmEmailTest {
    private val fixture = EmailConfirmationFixture()
    private val confirmEmail = ConfirmEmail(fixture.confirmations, fixture.accounts, fixture.tokens, fixture.clock)

    @Test
    fun `a valid link confirms the e-mail of the account and is used up at the same instant`() {
        val link = fixture.sendLink()
        fixture.clock.advance(Duration.ofHours(3))

        assertTrue(confirmEmail.execute(link))

        val now = fixture.clock.instant()
        assertEquals(mapOf(fixture.ana to now), fixture.accounts.emailConfirmedAt)
        assertEquals(now, fixture.confirmations.byAccount.getValue(fixture.ana).usedAt)
    }

    @Test
    fun `the second touch on the same link is refused and changes nothing`() {
        val link = fixture.sendLink()
        confirmEmail.execute(link)
        val confirmedAt = fixture.clock.instant()
        fixture.clock.advance(Duration.ofMinutes(1))

        assertFalse(confirmEmail.execute(link))

        assertEquals(mapOf(fixture.ana to confirmedAt), fixture.accounts.emailConfirmedAt)
        assertEquals(confirmedAt, fixture.confirmations.byAccount.getValue(fixture.ana).usedAt)
    }

    @Test
    fun `an expired link is refused, and the account stays unconfirmed`() {
        val link = fixture.sendLink()
        fixture.clock.advance(Duration.ofDays(7))

        assertFalse(confirmEmail.execute(link))

        assertTrue(fixture.accounts.emailConfirmedAt.isEmpty())
    }

    @Test
    fun `a link replaced by a newer one is refused, and the newer one still works`() {
        val previous = fixture.sendLink()
        val newer = fixture.sendLink()

        assertFalse(confirmEmail.execute(previous))
        assertTrue(fixture.accounts.emailConfirmedAt.isEmpty())
        assertTrue(confirmEmail.execute(newer))
    }

    @Test
    fun `a link that was never sent is refused`() {
        val neverSent = fixture.prepareLinkThatIsNeverSent()

        assertFalse(confirmEmail.execute(neverSent))

        assertTrue(fixture.accounts.emailConfirmedAt.isEmpty())
    }

    @Test
    fun `an unknown code is refused`() {
        fixture.sendLink()

        assertFalse(confirmEmail.execute(ConfirmationToken("inventado")))

        assertTrue(fixture.accounts.emailConfirmedAt.isEmpty())
    }
}
