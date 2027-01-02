package jandaira.accounts.adapters

import jandaira.accounts.domain.AccountContact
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

    @get:Schema(required = true, description = "E-mail da conta, para o aviso de confirmação.")
    val accountEmail: String = session.accountEmail

    @get:Schema(required = true, description = "Falso até a pessoa confirmar o e-mail pelo link da mensagem.")
    val emailConfirmed: Boolean = session.isEmailConfirmed

    @get:Schema(
        required = true,
        description = "Verdadeiro se a conta tem o papel de Administrador. Lido do banco a cada pedido.",
    )
    val administrator: Boolean = session.isAdministrator

    @get:Schema(required = true, description = "Verdadeiro se a conta tem o papel de Revisor. Lido do banco a cada pedido.")
    val reviewer: Boolean = session.isReviewer
}

/** Não é "data class" porque o toString mostraria o código do link. */
@Schema(name = "EmailConfirmationRequest")
class EmailConfirmationRequest(code: String?) {
    @get:Schema(required = true, description = "O código do link, que vem depois do #. Campo que não vem vale como vazio.")
    val code: String = code.orEmpty()
}

@Schema(name = "EmailConfirmationDetails")
class EmailConfirmationDetails(contact: AccountContact) {
    @get:Schema(required = true, description = "Nome da conta do link, para a pessoa conferir se é a dela.")
    val accountName: String = contact.name

    @get:Schema(required = true, description = "E-mail da conta do link.")
    val accountEmail: String = contact.email
}

/** Campo que não vem, ou vem nulo, vale como vazio. Não é "data class" porque o toString mostraria o e-mail. */
@Schema(name = "PasswordResetCodeRequest")
class PasswordResetCodeRequest(email: String?) {
    @get:Schema(required = true, description = "Maiúsculas e espaços nas pontas não fazem diferença.")
    val email: String = email.orEmpty()
}

/** Campo que não vem, ou vem nulo, vale como vazio. Não é "data class" porque o toString mostraria o código. */
@Schema(name = "PasswordResetCodeCheck")
class PasswordResetCodeCheck(email: String?, code: String?) {
    @get:Schema(required = true, description = "O e-mail para o qual o código foi pedido.")
    val email: String = email.orEmpty()

    @get:Schema(required = true, description = "Os 6 números da mensagem. Espaços e traços entre eles não contam.")
    val code: String = code.orEmpty()
}

/** Campo que não vem, ou vem nulo, vale como vazio. Não é "data class" porque o toString mostraria a senha. */
@Schema(name = "NewPasswordRequest")
class NewPasswordRequest(password: String?) {
    @get:Schema(
        required = true,
        description = "10 ou mais caracteres, com A-Z, a-z, 0-9 e um sinal, sem nenhum repetido.",
    )
    val password: String = password.orEmpty()
}
