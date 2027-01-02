package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.WrittenValue
import java.util.UUID

/** A senha de toda conta da tela, e uma que não é de ninguém. */
const val RIGHT_PASSWORD = "x"
const val WRONG_PASSWORD = "y"

/** A tela "Mudar papel" com as portas em memória: contas, histórico, eventos e quem está com a conta aberta. */
class RoleScreenFixture {
    val accounts = InMemoryAccounts()
    val roleHistory = InMemoryRoleHistory()
    val events = InMemoryAccountEvents()
    val clock = ManualClock()
    val failedSignIns = InMemoryFailedSignIns()
    val passwordHasher = CountingPasswordHasher()
    val network = ClientNetwork(byteArrayOf(10, 0, 0, 1))
    val token = SessionToken("aberta")
    val vitor = account("vitor@exemplo.com", role = Role.ADMINISTRATOR)

    fun account(email: String, isConfirmed: Boolean = true, role: Role? = null): AccountId {
        val name = (PersonName.check("Ana Souza") as Accepted).value
        val id = checkNotNull(accounts.add(name, (Email.check(email) as Accepted).value, PasswordHash(RIGHT_PASSWORD)))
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
        password: String? = null,
    ) = send(
        RequestedRoleText(
            "${account.value}", WrittenValue(role?.name), WrittenValue(lastChange?.toString()), WrittenValue(password),
        ),
        by,
    )

    fun send(
        text: RequestedRoleText,
        by: AccountId = vitor,
        role: Role? = Role.ADMINISTRATOR,
        token: SessionToken? = this.token,
    ): AccountRoleResult {
        val wait = ReadSignInWait(failedSignIns, clock)
        val count = CountPasswordCheck(wait, failedSignIns, accounts, clock)
        val confirmPassword = ConfirmPassword(accounts, passwordHasher, wait, count)
        val conclude = ConcludeRoleChange(accounts, roleHistory, events, clock)
        return ChangeAccountRole(sessionOf(by, role), accounts, roleHistory, confirmPassword, conclude)
            .execute(token, text, network)
    }

    private fun sessionOf(account: AccountId, role: Role?): ReadSession {
        val email = accounts.read(account)?.email ?: "ninguem@exemplo.com"
        return ReadSession(OneSession(token, Session(account, "Vitor", email, true, role)), NumberedSessionTokens(), clock)
    }
}
