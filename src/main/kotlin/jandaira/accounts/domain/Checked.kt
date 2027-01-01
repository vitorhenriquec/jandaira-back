package jandaira.accounts.domain

/** Resultado de conferir um campo: o valor pronto para usar ou tudo o que está errado nele. */
sealed interface Checked<out T> {
    val violations: List<Violation>
}

data class Accepted<out T>(val value: T) : Checked<T> {
    override val violations get() = emptyList<Violation>()
}

data class Rejected(override val violations: List<Violation>) : Checked<Nothing>
