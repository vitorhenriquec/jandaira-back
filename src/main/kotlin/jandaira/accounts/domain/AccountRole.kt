package jandaira.accounts.domain

import java.util.UUID

/** Uma conta e o papel dela, como a tela "Mudar papel" precisa. [lastRoleChange] é nulo se o papel nunca mudou. */
class AccountRole(
    val id: AccountId,
    val name: String,
    val email: String,
    val role: Role?,
    val isEmailConfirmed: Boolean,
    val lastRoleChange: UUID?,
) {
    constructor(account: Account, role: Role?, lastRoleChange: UUID?) :
        this(account.id, account.name, account.email, role, account.isEmailConfirmed, lastRoleChange)

    override fun toString() = "AccountRole(***)"
}
