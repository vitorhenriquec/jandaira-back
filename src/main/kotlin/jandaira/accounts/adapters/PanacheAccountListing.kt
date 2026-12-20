package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.AccountListing
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.AccountOrder
import jandaira.accounts.domain.AccountPage
import jandaira.accounts.domain.AccountQuery
import jandaira.accounts.domain.ListedAccount
import jandaira.accounts.domain.Role
import org.hibernate.query.SelectionQuery
import java.time.Instant
import java.util.UUID

// O total vem em cada linha, da mesma leitura das contas. Só as colunas da lista: o resumo da senha nem sai do banco.
private const val SELECT_PAGE = """
    select account.id, account.name, account.email, account.role, account.emailConfirmedAt, count(*) over ()
    from AccountEntity account
"""
private const val SELECT_TOTAL = "select count(*) from AccountEntity account"

private const val NAME_AS_SEARCHED = "function('common.search_text', account.name)"
private const val EMAIL_AS_SEARCHED = "function('common.search_text', account.email)"

@ApplicationScoped
class PanacheAccountListing(private val entities: AccountEntities) : AccountListing {
    override fun find(query: AccountQuery): AccountPage {
        val rows = createQuery("$SELECT_PAGE ${conditionsOf(query)} ${orderOf(query)}", query, Array<Any?>::class.java)
            .setFirstResult(query.page.firstItem).setMaxResults(query.page.size).resultList
        // Sem nenhuma linha, não há onde ler o total: a página pode só ter passado da última.
        val total = rows.firstOrNull()?.let { it[5] as Long } ?: count(query)
        return AccountPage(rows.map(::toListedAccount), total)
    }

    private fun count(query: AccountQuery): Long =
        checkNotNull(createQuery("$SELECT_TOTAL ${conditionsOf(query)}", query, Long::class.javaObjectType).singleResult)

    private fun <T : Any> createQuery(hql: String, query: AccountQuery, resultType: Class<T>): SelectionQuery<T> {
        val selection = entities.getSession().createSelectionQuery(hql, resultType)
        query.role?.let { selection.setParameter("role", it.name) }
        query.search.terms.forEachIndexed { index, term -> selection.setParameter("term$index", term) }
        return selection
    }

    /** Só nomes de parâmetros entram no texto da consulta, nunca o que foi buscado. */
    private fun conditionsOf(query: AccountQuery): String {
        val role = listOfNotNull(query.role?.let { "account.role = :role" })
        val conditions = role + query.search.terms.indices.map(::conditionOfTerm)
        return if (conditions.isEmpty()) "" else conditions.joinToString(" and ", prefix = "where ")
    }

    // "locate", e não "like": para ele, "%" e "_" são letras como as outras.
    private fun conditionOfTerm(index: Int): String {
        val term = "function('common.search_text', :term$index)"
        return "(locate($term, $NAME_AS_SEARCHED) > 0 or locate($term, $EMAIL_AS_SEARCHED) > 0)"
    }

    private fun orderOf(query: AccountQuery): String = when (query.order) {
        AccountOrder.NAME_ASC -> "order by $NAME_AS_SEARCHED, account.id"
        AccountOrder.NAME_DESC -> "order by $NAME_AS_SEARCHED desc, account.id"
        AccountOrder.NEWEST -> "order by account.createdAt desc, account.id"
        AccountOrder.OLDEST -> "order by account.createdAt, account.id"
    }

    private fun toListedAccount(row: Array<Any?>) = ListedAccount(
        AccountId(row[0] as UUID), row[1] as String, row[2] as String,
        role = (row[3] as String?)?.let(Role::valueOf),
        isEmailConfirmed = row[4] as Instant? != null,
    )
}
