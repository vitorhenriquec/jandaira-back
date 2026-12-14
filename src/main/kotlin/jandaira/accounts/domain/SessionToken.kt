package jandaira.accounts.domain

/** Código que abre a sessão. Só o navegador da pessoa o guarda; o banco conhece apenas o resumo. */
class SessionToken(val value: String) {
    override fun toString() = "SessionToken(***)"
}

class SessionTokenHash(val bytes: ByteArray) {
    override fun toString() = "SessionTokenHash(***)"
}
