package jandaira.accounts.domain

/** Senha digitada para entrar. Não segue regra nenhuma: fora da regra, é só uma senha que não confere. */
class PasswordAttempt(text: String) {
    private val value = normalizePassword(text)

    fun toByteArray(): ByteArray = value.toByteArray()

    override fun toString() = "PasswordAttempt(***)"
}
