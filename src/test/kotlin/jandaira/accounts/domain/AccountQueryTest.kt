package jandaira.accounts.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AccountQueryTest {
    @Test
    fun `without anything asked, shows the first 20 accounts by name, whatever the role`() {
        listOf(AccountQueryText(), AccountQueryText("", "", "", "", "")).forEach {
            val query = accepted(it)
            assertEquals(emptyList<String>(), query.search.terms)
            assertNull(query.role)
            assertEquals(AccountOrder.NAME_ASC, query.order)
            assertEquals(0 to 20, query.page.index to query.page.size)
        }
    }

    @Test
    fun `reads the search, the role, the order and the page`() {
        val query = accepted(AccountQueryText(" nunes  elisa ", "REVIEWER", "NEWEST", "3", "50"))

        assertEquals(listOf("nunes", "elisa"), query.search.terms)
        assertEquals(Role.REVIEWER, query.role)
        assertEquals(AccountOrder.NEWEST, query.order)
        assertEquals(150, query.page.firstItem)
    }

    @Test
    fun `a search with only spaces is no search`() {
        assertEquals(emptyList<String>(), accepted(AccountQueryText(search = "  \t ")).search.terms)
    }

    @Test
    fun `refuses a search that no name or e-mail could match`() {
        assertNotNull(AccountQuery.check(AccountQueryText(search = "a".repeat(254))))
        listOf("a".repeat(255), "ana\u0000", "ana\uD800").forEach {
            assertNull(AccountQuery.check(AccountQueryText(search = it)))
        }
    }

    @Test
    fun `accepts from 1 to 100 accounts on a page`() {
        listOf("1", "100").forEach { assertNotNull(AccountQuery.check(AccountQueryText(size = it)), it) }
        listOf("0", "101", "-1", "abc", "1.5").forEach { assertNull(AccountQuery.check(AccountQueryText(size = it)), it) }
    }

    @Test
    fun `refuses a page that does not exist in any list`() {
        listOf("-1", "abc", "2147483647", "99999999999").forEach {
            assertNull(AccountQuery.check(AccountQueryText(page = it)), it)
        }
    }

    @Test
    fun `refuses a role or an order that is not foreseen`() {
        listOf("x", "reviewer", "AUTHOR").forEach { assertNull(AccountQuery.check(AccountQueryText(role = it)), it) }
        listOf("x", "name_asc", "EMAIL_ASC").forEach { assertNull(AccountQuery.check(AccountQueryText(order = it)), it) }
    }

    @Test
    fun `never shows what was searched when written as text`() {
        val text = AccountQueryText(search = "elisa")
        assertFalse("$text ${accepted(text).search}".contains("elisa"))
    }

    private fun accepted(text: AccountQueryText) = checkNotNull(AccountQuery.check(text))
}
