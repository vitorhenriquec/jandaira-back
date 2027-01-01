package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.CountedSignUp
import jandaira.accounts.domain.CountedSignUp.CREATED
import jandaira.accounts.domain.CountedSignUp.EMAIL_ALREADY_USED
import jandaira.accounts.domain.SignUpLimit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration

private val HOME = ClientNetwork(byteArrayOf(10, 0, 0, 2))

class ReadSignUpWaitTest {
    private val countedSignUps = InMemoryCountedSignUps()
    private val clock = ManualClock()
    private val readSignUpWait = ReadSignUpWait(countedSignUps, clock)

    @Test
    fun `60 accounts in an hour wait until the oldest of them completes the hour, only in that network`() {
        count(CREATED, 59)
        assertNull(readSignUpWait.execute(SCHOOL_NETWORK))
        pass(minutes = 50)
        count(CREATED, 1)

        assertWait(SignUpLimit.ACCOUNTS, minutes = 10)
        assertNull(readSignUpWait.execute(HOME))

        pass(minutes = 10)
        assertNull(readSignUpWait.execute(SCHOOL_NETWORK))
    }

    @Test
    fun `20 e-mails already used in 15 minutes wait 15 minutes from the twentieth`() {
        count(EMAIL_ALREADY_USED, 19)
        assertNull(readSignUpWait.execute(SCHOOL_NETWORK))
        pass(minutes = 14)
        count(EMAIL_ALREADY_USED, 1)

        assertWait(SignUpLimit.USED_EMAILS, minutes = 15)

        pass(minutes = 15)
        assertNull(readSignUpWait.execute(SCHOOL_NETWORK))
    }

    @Test
    fun `accounts and e-mails already used are counted apart`() {
        count(CREATED, 59)
        count(EMAIL_ALREADY_USED, 19)

        assertNull(readSignUpWait.execute(SCHOOL_NETWORK))
    }

    @Test
    fun `when both limits block, the longer wait counts, with its own limit, whichever it is`() {
        count(CREATED, 60)
        pass(minutes = 30)
        count(EMAIL_ALREADY_USED, 20)
        assertWait(SignUpLimit.ACCOUNTS, minutes = 30)

        pass(minutes = 29)
        count(EMAIL_ALREADY_USED, 20)
        assertWait(SignUpLimit.USED_EMAILS, minutes = 15)
    }

    private fun count(outcome: CountedSignUp, times: Int) =
        repeat(times) { countedSignUps.add(SCHOOL_NETWORK, outcome, clock.instant()) }

    private fun pass(minutes: Long) = clock.advance(Duration.ofMinutes(minutes))

    private fun assertWait(limit: SignUpLimit, minutes: Long) {
        val wait = checkNotNull(readSignUpWait.execute(SCHOOL_NETWORK))
        assertEquals(limit to Duration.ofMinutes(minutes), wait.limit to wait.remaining)
    }
}
