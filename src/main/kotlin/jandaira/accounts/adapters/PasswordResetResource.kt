package jandaira.accounts.adapters

import io.vertx.core.http.HttpServerRequest
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.ChangePasswordByCode
import jandaira.accounts.application.CheckPasswordResetCode
import jandaira.accounts.application.PasswordChange
import jandaira.accounts.application.RequestPasswordResetCode
import jandaira.accounts.application.ResetCodeCheck
import jandaira.accounts.application.ResetCodeRequestResult
import jandaira.accounts.domain.ResetPermission
import jandaira.http.CSRF_HEADER
import jandaira.http.PROBLEM_JSON
import jandaira.http.Problem
import org.eclipse.microprofile.openapi.annotations.Operation
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType
import org.eclipse.microprofile.openapi.annotations.headers.Header
import org.eclipse.microprofile.openapi.annotations.media.Content
import org.eclipse.microprofile.openapi.annotations.media.Schema
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse

private const val CSRF_DESCRIPTION = "Proteção CSRF. Vale qualquer valor, desde que o cabeçalho venha."

/**
 * "Esqueci a senha" (AD-31): pedir o código, conferi-lo e trocar a senha. O e-mail, o código e a senha vão só no
 * corpo, nunca no endereço, para não chegar ao log do Caddy. Nenhuma das rotas abre sessão.
 */
@Path("/v1/password-reset")
class PasswordResetResource(
    private val requestPasswordResetCode: RequestPasswordResetCode,
    private val checkPasswordResetCode: CheckPasswordResetCode,
    private val changePasswordByCode: ChangePasswordByCode,
) {
    @POST
    @Path("/requests")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(PROBLEM_JSON)
    @Operation(
        operationId = "requestPasswordResetCode",
        summary = "Pede o código de troca de senha. A resposta é a mesma, com ou sem conta para o e-mail.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = CSRF_DESCRIPTION,
    )
    @APIResponse(
        responseCode = "202",
        description = "Pedido aceito, com ou sem conta. Se o e-mail tem conta, a mensagem sai em seguida, com um código " +
            "que vale 15 minutos. Os anteriores deixam de valer quando ela sai.",
    )
    @APIResponse(
        responseCode = "400", description = "O corpo do pedido não está no formato esperado.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "403", description = "Falta a proteção CSRF.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "422", description = "O e-mail está fora da regra, como no cadastro; `errors` diz por quê.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "429",
        description = "Pedidos demais, com ou sem conta: para o e-mail, 1 por minuto, 5 por hora e 10 por dia; para a " +
            "rede, 60 por hora. `limit` diz qual barrou, o de espera maior. O pedido recusado não conta, e o código " +
            "atual continua como estava.",
        headers = [
            Header(
                name = HttpHeaders.RETRY_AFTER, required = true, schema = Schema(type = SchemaType.INTEGER),
                description = "Quantos segundos faltam para poder pedir de novo.",
            ),
        ],
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = TooManyResetCodesProblem::class))],
    )
    fun request(
        @RequestBody(required = true) request: PasswordResetCodeRequest?,
        @Context httpRequest: HttpServerRequest,
    ): Response =
        when (val result = requestPasswordResetCode.execute(bodyOf(request).email, httpRequest.clientNetwork())) {
            ResetCodeRequestResult.Accepted -> Response.accepted().header(HttpHeaders.CACHE_CONTROL, "no-store").build()
            is ResetCodeRequestResult.Refused -> refusedFields(result.violations)
            is ResetCodeRequestResult.MustWait -> tooManyRequests(TooManyResetCodesProblem(result.limit), result.remaining)
        }

    @POST
    @Path("/code")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(PROBLEM_JSON)
    @Operation(
        operationId = "checkPasswordResetCode",
        summary = "Confere o código e dá, num cookie próprio, a permissão de trocar a senha por 15 minutos. Não abre sessão.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = CSRF_DESCRIPTION,
    )
    @APIResponse(responseCode = "204", description = "O código vale. A permissão vai no cookie, que o site não lê.")
    @APIResponse(
        responseCode = "400",
        description = "O corpo não está no formato esperado, ou o código não tem 6 caracteres. Não conta como erro.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "403", description = "Falta a proteção CSRF.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "410",
        description = "O código venceu, já trocou uma senha, foi trocado por um mais novo ou chegou a 5 erros. É também " +
            "a resposta ao quinto código errado e aos seguintes, e ao e-mail sem nenhum pedido. Peça outro.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "422",
        description = "O código não confere, com ou sem conta para o e-mail. `remainingAttempts` diz quantas tentativas " +
            "restam.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = WrongResetCodeProblem::class))],
    )
    fun check(@RequestBody(required = true) request: PasswordResetCodeCheck?): Response {
        val body = bodyOf(request)
        return when (val result = checkPasswordResetCode.execute(body.email, body.code)) {
            is ResetCodeCheck.Granted -> Response.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .cookie(passwordResetCookie(result.permission)).build()
            is ResetCodeCheck.Wrong -> WrongResetCodeProblem(result.remainingAttempts).toResponse()
            ResetCodeCheck.Gone -> codeGone()
            ResetCodeCheck.Malformed -> throw BadRequestException()
        }
    }

    @POST
    @Path("/password")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(PROBLEM_JSON)
    @Operation(
        operationId = "changePasswordByCode",
        summary = "Troca a senha com a permissão do cookie e fecha a conta em todos os aparelhos. Não abre sessão.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = CSRF_DESCRIPTION,
    )
    @APIResponse(
        responseCode = "204",
        description = "Senha trocada. Todas as sessões da conta acabaram, e os cookies da permissão e da sessão são apagados.",
    )
    @APIResponse(
        responseCode = "400", description = "O corpo do pedido não está no formato esperado.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "403", description = "Falta a proteção CSRF.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "410",
        description = "Sem permissão, ou passaram 15 minutos desde o código certo. A senha não muda; peça outro código.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "422",
        description = "A senha está fora da regra, como no cadastro; `errors` diz por quê. A permissão continua.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun change(
        @RequestBody(required = true) request: NewPasswordRequest?,
        // O navegador manda o cookie sozinho; nenhum código do site o lê.
        @Parameter(hidden = true) @CookieParam(PASSWORD_RESET_COOKIE_NAME) permission: String?,
    ): Response {
        val password = bodyOf(request).password
        return when (val result = changePasswordByCode.execute(permission?.let(::ResetPermission), password)) {
            PasswordChange.Changed -> Response.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .cookie(expiredPasswordResetCookie(), expiredSessionCookie()).build()
            is PasswordChange.Refused -> refusedFields(result.violations)
            PasswordChange.Expired -> Response.fromResponse(permissionGone()).cookie(expiredPasswordResetCookie()).build()
        }
    }

    // Corpo vazio ou "null" chega como nulo, apesar do contrato.
    private fun <T> bodyOf(request: T?): T = request ?: throw BadRequestException()

    // O mesmo título do código errado, para não ajudar quem tenta adivinhar códigos.
    private fun codeGone(): Response = Problem(
        Response.Status.GONE.statusCode, "Código inválido",
        "Peça outro código e use o número da mensagem mais nova.",
    ).toResponse()

    private fun permissionGone(): Response = Problem(
        Response.Status.GONE.statusCode, "Passaram 15 minutos",
        "Passaram 15 minutos desde que você usou o código. Peça outro para trocar a senha.",
    ).toResponse()
}
