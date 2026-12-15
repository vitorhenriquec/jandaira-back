package jandaira.accounts.domain

import java.text.Normalizer

/**
 * Um só jeito de escrever cada endereço, mesmo o que a regra recusa.
 * O mesmo "é" pode chegar como uma ou duas letras, conforme o aparelho.
 */
internal fun normalizeEmail(text: String): String = Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFC)

/** E-mail em minúsculas e sem espaços nas pontas, para a mesma pessoa não criar duas contas. */
class Email private constructor(val value: String) {
    override fun toString() = "Email(***)"

    companion object {
        private const val MAXIMUM_LENGTH = 254
        private val COMPLETE_ADDRESS = Regex("""[^\s\p{Z}@]+@[^\s\p{Z}@]+\.[^\s\p{Z}@]+""")

        fun check(text: String): Checked<Email> {
            val address = normalizeEmail(text)
            val code = violationOf(address) ?: return Accepted(Email(address))
            return Rejected(listOf(Violation(AccountField.EMAIL, code)))
        }

        private fun violationOf(address: String): ViolationCode? = when {
            address.isEmpty() -> ViolationCode.REQUIRED
            address.characterCount() > MAXIMUM_LENGTH -> ViolationCode.TOO_LONG
            address.hasUnstorableCharacter() -> ViolationCode.INVALID_CHARACTER
            !COMPLETE_ADDRESS.matches(address) -> ViolationCode.INCOMPLETE
            else -> null
        }
    }
}
