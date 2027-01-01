package jandaira.accounts.domain

import java.text.Normalizer

/** O mesmo "é" pode chegar como uma ou duas letras, conforme o aparelho. Vale ao criar a senha e ao entrar. */
internal fun normalizePassword(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

/** Senha que segue a regra. Só existe até virar resumo: nunca é gravada, devolvida nem escrita em log. */
class Password private constructor(private val value: String) {
    fun toByteArray(): ByteArray = value.toByteArray()

    override fun toString() = "Password(***)"

    companion object {
        private const val MINIMUM_LENGTH = 10
        private val UPPERCASE = Regex("[A-Z]")
        private val LOWERCASE = Regex("[a-z]")
        private val DIGIT = Regex("[0-9]")

        // Acento e espaço são aceitos, mas não são sinal. O mesmo conjunto vale no site:
        // lá, \s já inclui os espaços de \p{Z} e o U+FEFF.
        private val SYMBOL = Regex("""[^\p{L}\p{M}\p{N}\p{Z}\s\uFEFF]""")

        fun check(text: String): Checked<Password> {
            val password = normalizePassword(text)
            val codes = violationsOf(password)
            if (codes.isEmpty()) return Accepted(Password(password))
            return Rejected(codes.map { Violation(AccountField.PASSWORD, it) })
        }

        private fun violationsOf(password: String): List<ViolationCode> {
            if (password.isEmpty()) return listOf(ViolationCode.REQUIRED)
            return buildList {
                if (password.characterCount() < MINIMUM_LENGTH) add(ViolationCode.TOO_SHORT)
                if (!UPPERCASE.containsMatchIn(password)) add(ViolationCode.MISSING_UPPERCASE)
                if (!LOWERCASE.containsMatchIn(password)) add(ViolationCode.MISSING_LOWERCASE)
                if (!DIGIT.containsMatchIn(password)) add(ViolationCode.MISSING_DIGIT)
                if (!SYMBOL.containsMatchIn(password)) add(ViolationCode.MISSING_SYMBOL)
                if (password.hasRepeatedCharacter()) add(ViolationCode.REPEATED_CHARACTER)
            }
        }

        private fun String.hasRepeatedCharacter() = codePoints().distinct().count() < characterCount()
    }
}
