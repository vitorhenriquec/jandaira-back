package jandaira.accounts.domain

/** Resumo irreversível da senha, com o sal e os parâmetros do cálculo no mesmo texto. */
class PasswordHash(val encoded: String) {
    override fun toString() = "PasswordHash(***)"
}
