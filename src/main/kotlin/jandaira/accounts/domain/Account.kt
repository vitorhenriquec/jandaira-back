package jandaira.accounts.domain

/** Conta que já existe. O nome, o e-mail e o resumo da senha foram conferidos no cadastro. */
class Account(
    val id: AccountId,
    val name: String,
    val email: String,
    val passwordHash: PasswordHash,
    val isEmailConfirmed: Boolean,
    val role: Role? = null,
) {
    override fun toString() = "Account(***)"

    fun toSession() = Session(id, name, email, isEmailConfirmed, role)
}
