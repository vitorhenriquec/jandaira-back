package jandaira.accounts.application

import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.AccountPage
import jandaira.accounts.domain.AccountQuery
import jandaira.accounts.domain.AccountQueryText
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.SessionTokenHash
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import java.util.UUID

class ListAccountsTest {
    private val token = SessionToken("aberta")
    private val listing = RecordingListing()

    @Test
    fun `the administrator receives the page asked for`() {
        val result = listAs(Role.ADMINISTRATOR, AccountQueryText(page = "2")) as ListAccountsResult.Listed

        assertSame(listing.page, result.page)
        assertEquals(listOf(2), listing.queries.map { it.page.index })
    }

    @Test
    fun `refuses before looking at what was asked, and never searches`() {
        val unreadable = AccountQueryText(page = "abc")

        listOf(null, Role.REVIEWER).forEach {
            assertEquals(ListAccountsResult.NotAdministrator, listAs(it, unreadable))
        }
        assertEquals(ListAccountsResult.NoSession, listAs(Role.ADMINISTRATOR, unreadable, SessionToken("outra")))
        assertEquals(ListAccountsResult.NoSession, listAs(Role.ADMINISTRATOR, unreadable, null))
        assertEquals(emptyList<AccountQuery>(), listing.queries)
    }

    @Test
    fun `a value that is not foreseen never reaches the search`() {
        assertEquals(ListAccountsResult.UnknownValue, listAs(Role.ADMINISTRATOR, AccountQueryText(size = "101")))
        assertEquals(emptyList<AccountQuery>(), listing.queries)
    }

    private fun listAs(role: Role?, text: AccountQueryText, sentToken: SessionToken? = token): ListAccountsResult {
        val session = Session(AccountId(UUID.randomUUID()), "Vitor", "vitor@exemplo.com", true, role)
        val readSession = ReadSession(OneSession(token, session), NumberedSessionTokens())
        return ListAccounts(readSession, listing).execute(sentToken, text)
    }
}

private class RecordingListing : AccountListing {
    val page = AccountPage(emptyList(), 0)
    val queries = mutableListOf<AccountQuery>()

    override fun find(query: AccountQuery): AccountPage {
        queries += query
        return page
    }
}

/** Um navegador só com uma conta aberta. */
private class OneSession(private val token: SessionToken, private val session: Session) : Sessions by InMemorySessions() {
    override fun find(tokenHash: SessionTokenHash): Session? =
        session.takeIf { String(tokenHash.bytes) == token.value }
}
