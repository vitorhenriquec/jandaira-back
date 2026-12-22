package jandaira.accounts.domain

/**
 * Quantas senhas erradas seguidas uma conta aceita, de qualquer rede e sem prazo (AD-27). Os limites de espera param
 * quem insiste em uma rede; este, quem troca de rede ou espera. É o teto da NIST SP 800-63B. Com o centésimo erro, a
 * senha deixa de valer, e a pessoa cria outra por "Esqueci a senha".
 */
const val MAXIMUM_PASSWORD_FAILURES = 100

/** Senha digitada para entrar. Não segue regra nenhuma: fora da regra, é só uma senha que não confere. */
class PasswordAttempt(text: String) {
    private val value = normalizePassword(text)

    fun toByteArray(): ByteArray = value.toByteArray()

    override fun toString() = "PasswordAttempt(***)"
}
