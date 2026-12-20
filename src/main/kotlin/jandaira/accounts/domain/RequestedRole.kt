package jandaira.accounts.domain

import java.util.UUID

/** Um campo escrito no pedido, com texto ou com `null`. O campo que não veio, ou que não é texto, não tem valor. */
class WrittenValue(val text: String?)

/** O pedido de troca de papel, como chegou. Nulo é o campo ausente ou ilegível, diferente de um `null` escrito. */
class RequestedRoleText(
    val account: String,
    val role: WrittenValue?,
    val lastChange: WrittenValue?,
    /** Diferente dos outros: a senha que não veio chega como `null` escrito, e nulo é só o valor ilegível. */
    val password: WrittenValue? = WrittenValue(null),
)

/**
 * O papel pedido, nulo para ficar sem papel, a última mudança que quem pede viu, nula se não viu nenhuma, e a senha de
 * quem pede, nula se não veio ou veio vazia.
 */
class RequestedRole private constructor(val role: Role?, val lastChange: UUID?, val password: String?) {
    /** Dar ou retirar o papel de Administrador pede a senha de quem muda (AD-16). */
    fun needsPassword(current: Role?): Boolean = Role.ADMINISTRATOR in listOf(role, current)

    /** O mesmo pedido, de novo: a última mudança da conta já é a resposta dele. */
    fun isAnsweredBy(latest: RecordedRoleChange?, previous: RecordedRoleChange?, author: AccountId): Boolean =
        latest != null &&
            latest.change.author == RoleChangeAuthor.Person(author) &&
            latest.change.after == role &&
            previous?.id == lastChange

    companion object {
        /** Devolve nulo se falta um campo ou se algum valor não é um dos previstos. */
        fun check(text: RequestedRoleText): RequestedRole? {
            if (text.role == null || text.lastChange == null || text.password == null) return null
            val role = text.role.text?.let(::readRole)
            val lastChange = text.lastChange.text?.let(::readIdentifier)
            val isUnreadable = (role == null) != (text.role.text == null) ||
                (lastChange == null) != (text.lastChange.text == null)
            return if (isUnreadable) null else RequestedRole(role, lastChange, text.password.text?.ifEmpty { null })
        }

        private fun readRole(name: String): Role? = Role.entries.firstOrNull { it.name == name }
    }
}
