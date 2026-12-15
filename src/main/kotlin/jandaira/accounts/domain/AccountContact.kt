package jandaira.accounts.domain

/** Para quem a Jandaira escreve: o nome e o e-mail da conta. Nenhum dos dois vai para o log. */
class AccountContact(val name: String, val email: String) {
    override fun toString() = "AccountContact(***)"
}
