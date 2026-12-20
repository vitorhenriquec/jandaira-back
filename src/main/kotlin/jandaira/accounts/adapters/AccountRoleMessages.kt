package jandaira.accounts.adapters

import com.fasterxml.jackson.annotation.JsonCreator
import jandaira.accounts.domain.AccountRole
import jandaira.accounts.domain.RequestedRoleText
import jandaira.accounts.domain.WrittenValue
import org.eclipse.microprofile.openapi.annotations.media.Schema
import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * Recebe qualquer JSON. Com os tipos do contrato nos campos, o leitor responderia 400 antes de a API dizer 401 ou 404,
 * e o campo ausente chegaria igual ao `null` escrito.
 */
@Schema(name = "ChangeRoleRequest")
class ChangeRoleRequest @JsonCreator(mode = JsonCreator.Mode.DELEGATING) constructor(
    @field:Schema(hidden = true) private val body: JsonNode,
) {
    @get:Schema(required = true, enumeration = ["REVIEWER"], description = "O papel novo, ou nulo para tirar o de Revisor.")
    val role: String? get() = read("role")?.text

    @get:Schema(
        required = true, format = "uuid",
        description = "O lastRoleChange que a API informou desta conta, também quando ele é nulo. Se ele já não é o " +
            "último, outra pessoa mudou o papel, e nada muda.",
    )
    val lastRoleChange: String? get() = read("lastRoleChange")?.text

    fun toText(account: String) = RequestedRoleText(account, read("role"), read("lastRoleChange"))

    private fun read(field: String): WrittenValue? {
        val value = body.get(field) ?: return null
        return when {
            value.isNull -> WrittenValue(null)
            value.isString -> WrittenValue(value.stringValue())
            else -> null
        }
    }
}

/** A conta da tela "Mudar papel", só com o que ela mostra e com o que a troca precisa. */
@Schema(name = "AccountRole")
class AccountRoleResponse(account: AccountRole) {
    @get:Schema(required = true)
    val id: UUID = account.id.value

    @get:Schema(required = true)
    val name: String = account.name

    @get:Schema(required = true)
    val email: String = account.email

    // A conta de administrador não sai por aqui. Como texto, pelo mesmo motivo de ListedAccountResponse.
    @get:Schema(required = true, enumeration = ["REVIEWER"], description = "Nulo se a conta não tem papel.")
    val role: String? = account.role?.name

    @get:Schema(required = true, description = "Falso até a pessoa confirmar o e-mail. Antes disso, não pode ter papel.")
    val emailConfirmed: Boolean = account.isEmailConfirmed

    // Como texto: com UUID?, o contrato sairia com o mesmo tipo repetido várias vezes.
    @get:Schema(
        required = true, format = "uuid",
        description = "A última mudança de papel desta conta, ou nulo. A troca a manda de volta.",
    )
    val lastRoleChange: String? = account.lastRoleChange?.toString()
}
