package jandaira.accounts.domain

import java.util.UUID

data class AccountId(val value: UUID) {
    companion object {
        /** Devolve nulo se o texto não é um identificador. */
        fun check(text: String): AccountId? = readIdentifier(text)?.let(::AccountId)
    }
}

/** Só a forma completa vale: `UUID.fromString` também aceitaria "1-1-1-1-1". */
fun readIdentifier(text: String): UUID? = try {
    UUID.fromString(text).takeIf { it.toString().equals(text, ignoreCase = true) }
} catch (_: IllegalArgumentException) {
    null
}
