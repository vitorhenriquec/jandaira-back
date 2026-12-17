package jandaira.accounts.application

import jandaira.accounts.domain.Account
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.Role
import java.time.Instant

interface Accounts {
    /** Devolve nulo se o e-mail já tem conta, também quando dois cadastros chegam juntos. */
    fun add(name: PersonName, email: Email, passwordHash: PasswordHash): AccountId?

    fun findByEmail(email: Email): Account?

    /** Devolve nulo se a conta não existe mais. */
    fun find(account: AccountId): AccountContact?

    /** Marca o e-mail da conta como confirmado. Se ele já estava, guarda a primeira vez. */
    fun confirmEmail(account: AccountId, confirmedAt: Instant)

    fun changePassword(account: AccountId, passwordHash: PasswordHash)

    /**
     * Troca o papel da conta só se ele ainda é [from], e diz se trocou. De dois pedidos ao mesmo tempo, só um
     * troca: o outro encontra o papel já trocado.
     */
    fun changeRole(account: AccountId, from: Role?, to: Role): Boolean
}
