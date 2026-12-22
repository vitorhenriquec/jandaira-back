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

    /** Troca a senha e zera a contagem de senhas erradas: a nova vale, mesmo que a antiga já não valesse. */
    fun changePassword(account: AccountId, passwordHash: PasswordHash)

    /** Soma 1 às senhas erradas seguidas da conta. Sem conta para o e-mail, nada muda. */
    fun countWrongPassword(email: Email)

    /**
     * Zera a contagem e devolve verdadeiro se a senha ainda vale: [verified], o resumo que conferiu, continua sendo o
     * da conta, e ela não chegou ao limite de erros. Senão, nada muda.
     */
    fun acceptPassword(email: Email, verified: PasswordHash): Boolean

    /** A conta inteira, sem travar. Devolve nulo se ela não existe. */
    fun read(account: AccountId): Account?

    /**
     * Lê a conta e a trava até o fim da transação. Quem troca um papel lê sempre por aqui: de dois pedidos ao mesmo
     * tempo, o segundo espera e já encontra a conta como o primeiro a deixou. Devolve nulo se ela não existe.
     */
    fun lock(account: AccountId): Account?

    fun lock(email: Email): Account?

    /**
     * Trava a conta e todas as de administrador até o fim da transação, em uma consulta só e sempre na mesma ordem:
     * dois pedidos não tiram os dois últimos administradores, nem esperam um pelo outro. A conta vem na lista mesmo sem
     * o papel, e falta se não existe.
     */
    fun lockWithAdministrators(account: AccountId): List<Account>

    fun countAdministrators(): Long

    /** Se a conta que tem este papel é a única de administrador. */
    fun isOnlyAdministrator(role: Role?): Boolean = role == Role.ADMINISTRATOR && countAdministrators() == 1L

    /** Troca o papel de uma conta já travada. Nulo é sem papel. */
    fun changeRole(account: AccountId, to: Role?)
}
