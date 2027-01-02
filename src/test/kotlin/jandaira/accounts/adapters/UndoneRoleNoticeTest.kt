package jandaira.accounts.adapters

import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.TestProfile
import jakarta.inject.Inject
import jandaira.Mailbox
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.ManualClock
import jandaira.accounts.changeRole
import jandaira.accounts.createAdministrator
import jandaira.accounts.newEmail
import jandaira.events.EventsDatabase
import jandaira.events.adapters.ApiOnly
import jandaira.events.application.HandlePendingEvents
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

/** O papel muda de novo com o worker parado. Quando ele volta, só a última mudança vale. */
@QuarkusTest
@TestProfile(ApiOnly::class)
class UndoneRoleNoticeTest {
    @Inject
    lateinit var accounts: AccountsDatabase

    @Inject
    lateinit var events: EventsDatabase

    @Inject
    lateinit var clock: ManualClock

    @Inject
    lateinit var handlePendingEvents: HandlePendingEvents

    private val mailbox = Mailbox()
    private val administrator by lazy { createAdministrator(accounts) }

    @Test
    fun `E01-REQ-39 giving and undoing before the message goes out sends nothing`() {
        val email = newEmail()
        val changes = changeInOrder(email, "REVIEWER", null)

        turnTheWorkerOn()

        assertNotNull(events.eventsAbout(changes.first()).single().handledAt)
        assertEquals(0, mailbox.count(email))
        assertTrue(accounts.roleNoticesOf(email).isEmpty())
    }

    @Test
    fun `giving, undoing and giving again sends one message only`() {
        val email = newEmail()
        changeInOrder(email, "REVIEWER", null, "REVIEWER")

        turnTheWorkerOn()

        assertEquals(1, mailbox.allWith(REVIEWER_GRANTED_SUBJECT, email).size)
    }

    private fun changeInOrder(email: String, vararg roles: String?): List<UUID> {
        val account = accounts.insertAccount("Elisa", email, emailConfirmedAt = clock.instant())
        var last: String? = null
        return roles.map { role ->
            last = changeRole(administrator, account, role, last).then().statusCode(200).extract().path("lastRoleChange")
            UUID.fromString(last)
        }
    }

    private fun turnTheWorkerOn() {
        do {
            val round = handlePendingEvents.execute()
        } while (round.claimed > 0)
    }
}
