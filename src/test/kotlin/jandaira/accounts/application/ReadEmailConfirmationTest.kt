package jandaira.accounts.application

import jandaira.accounts.domain.ConfirmationToken
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class ReadEmailConfirmationTest {
    private val fixture = EmailConfirmationFixture()
    private val readEmailConfirmation =
        ReadEmailConfirmation(fixture.confirmations, fixture.accounts, fixture.tokens, fixture.clock)
    private val confirmEmail = ConfirmEmail(fixture.confirmations, fixture.accounts, fixture.tokens, fixture.clock)

    @Test
    fun `a valid link shows the name and the e-mail of the account, and confirms nothing`() {
        val link = fixture.sendLink()

        val contact = checkNotNull(readEmailConfirmation.execute(link))

        assertEquals("Ana Souza" to "ana@exemplo.com", contact.name to contact.email)
        assertTrue(fixture.accounts.emailConfirmedAt.isEmpty())
        assertNull(fixture.confirmations.byAccount.getValue(fixture.ana).usedAt, "abrir não gasta o link")
    }

    @Test
    fun `a used link shows nothing`() {
        val link = fixture.sendLink()
        confirmEmail.execute(link)

        assertNull(readEmailConfirmation.execute(link))
    }

    @Test
    fun `a link is valid until one instant before the deadline, and not at it`() {
        val link = fixture.sendLink()

        fixture.clock.advance(Duration.ofDays(7).minusNanos(1))
        checkNotNull(readEmailConfirmation.execute(link))
        fixture.clock.advance(Duration.ofNanos(1))
        assertNull(readEmailConfirmation.execute(link))
    }

    @Test
    fun `a link replaced by a newer one shows nothing`() {
        val previous = fixture.sendLink()
        val newer = fixture.sendLink()

        assertNull(readEmailConfirmation.execute(previous))
        checkNotNull(readEmailConfirmation.execute(newer))
    }

    @Test
    fun `a link that was never sent shows nothing`() {
        val neverSent = fixture.prepareLinkThatIsNeverSent()

        assertNull(fixture.confirmations.byAccount.getValue(fixture.ana).expiresAt)
        assertNull(readEmailConfirmation.execute(neverSent))
    }

    @Test
    fun `an unknown code shows nothing`() {
        fixture.sendLink()

        assertNull(readEmailConfirmation.execute(ConfirmationToken("inventado")))
        assertNull(readEmailConfirmation.execute(ConfirmationToken("")))
    }
}
