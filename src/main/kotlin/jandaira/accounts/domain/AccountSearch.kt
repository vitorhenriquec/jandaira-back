package jandaira.accounts.domain

private val SPACES = Regex("\\s+")

/** O que o administrador procura: a conta precisa ter todas as palavras, cada uma no nome ou no e-mail. */
class AccountSearch private constructor(val terms: List<String>) {
    // O termo pode ser o nome ou o e-mail de alguém.
    override fun toString() = "AccountSearch(***)"

    companion object {
        // Nenhum nome ou e-mail é maior do que o maior e-mail.
        private const val MAXIMUM_LENGTH = 254

        /** Devolve nulo se o texto é longo demais ou tem um caractere que o banco não guarda. */
        fun check(text: String): AccountSearch? {
            val terms = text.split(SPACES).filter(String::isNotEmpty)
            if (text.characterCount() > MAXIMUM_LENGTH || terms.any(String::hasUnstorableCharacter)) return null
            return AccountSearch(terms)
        }
    }
}
