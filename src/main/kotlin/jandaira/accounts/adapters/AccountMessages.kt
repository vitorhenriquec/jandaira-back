package jandaira.accounts.adapters

import jandaira.accounts.domain.Session
import org.eclipse.microprofile.openapi.annotations.media.Schema
import java.util.UUID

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

/** Campo que não vem, ou vem nulo, vale como vazio. Não é "data class" porque o toString mostraria a senha. */
@Schema(name = "SignInRequest")
class SignInRequest(email: String?, password: String?) {
    @get:Schema(required = true, description = "Maiúsculas e espaços nas pontas não fazem diferença.")
    val email: String = email.orEmpty()

    @get:Schema(required = true, description = "A regra da senha não é conferida aqui.")
    val password: String = password.orEmpty()
}

@Schema(name = "Session")
class SessionResponse(session: Session) {
    @get:Schema(required = true, description = "Diz se a conta é a mesma, porque duas pessoas podem ter o mesmo nome.")
    val accountId: UUID = session.accountId.value

    @get:Schema(required = true, description = "Nome da pessoa que está com a conta aberta.")
    val accountName: String = session.accountName
}
