package jandaira.accounts.adapters

import org.eclipse.microprofile.openapi.annotations.media.Schema

/** Campo que não vem, ou vem nulo, vale como vazio. Não é "data class" porque o toString mostraria a senha. */
@Schema(name = "CreateAccountRequest")
class CreateAccountRequest(name: String?, email: String?, password: String?) {
    @get:Schema(required = true, description = "Até 120 caracteres. Aparece nas aulas publicadas.")
    val name: String = name.orEmpty()

    @get:Schema(required = true, description = "Até 254 caracteres. Não pode ser corrigido depois.")
    val email: String = email.orEmpty()

    @get:Schema(
        required = true,
        description = "10 ou mais caracteres, com A-Z, a-z, 0-9 e um sinal, sem nenhum repetido.",
    )
    val password: String = password.orEmpty()
}

@Schema(name = "Session")
class SessionResponse(
    @get:Schema(required = true, description = "Nome da pessoa que está com a conta aberta.")
    val accountName: String,
)
