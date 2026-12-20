package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.WrittenValue
import java.util.UUID

/** A tela "Mudar papel" com as portas em memória: contas, histórico, eventos e quem está com a conta aberta. */
class RoleScreenFixture {
    val accounts = InMemoryAccounts()
    val roleHistory = InMemoryRoleHistory()
    val events = InMemoryAccountEvents()
    val clock = ManualClock()
    val vitor = AccountId(UUID.randomUUID())
    val token = SessionToken("aberta")

    fun account(email: String, isConfirmed: Boolean = true, role: Role? = null): AccountId {
        val name = (PersonName.check("Ana Souza") as Accepted).value
        val id = checkNotNull(accounts.add(name, (Email.check(email) as Accepted).value, PasswordHash("x")))
        if (isConfirmed) accounts.confirmEmail(id, clock.instant())
        accounts.changeRole(id, role)
        return id
    }

    fun read(account: String, role: Role? = Role.ADMINISTRATOR, token: SessionToken? = this.token) =
        ReadAccountRole(sessionOf(vitor, role), accounts, roleHistory).execute(token, account)

    fun change(
        account: AccountId,
        role: Role?,
        lastChange: UUID?,
        by: AccountId = vitor,
    ) = send(RequestedRoleText("${account.value}", WrittenValue(role?.name), WrittenValue(lastChange?.toString())), by)

    fun send(
        text: RequestedRoleText,
        by: AccountId = vitor,
        role: Role? = Role.ADMINISTRATOR,
        token: SessionToken? = this.token,
    ) = ChangeReviewerRole(sessionOf(by, role), accounts, roleHistory, events, clock).execute(token, text)

    private fun sessionOf(account: AccountId, role: Role?) =
        ReadSession(OneSession(token, Session(account, "Vitor", "vitor@exemplo.com", true, role)), NumberedSessionTokens())
}
