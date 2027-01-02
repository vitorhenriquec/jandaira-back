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
import jandaira.accounts.application.AccountCreation
import jandaira.accounts.application.CreateAccount
import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.Violation
import jandaira.accounts.domain.ViolationCode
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

@Path("/v1/accounts")
class AccountResource(private val createAccount: CreateAccount) {
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON, PROBLEM_JSON)
    @Operation(
        operationId = "createAccount",
        summary = "Cria a conta e abre a sessão, em um cookie, e fecha a que estava aberta neste navegador.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = "Proteção CSRF. Vale qualquer valor, desde que o cabeçalho venha.",
    )
    @APIResponse(
        responseCode = "201", description = "Conta criada.",
        content = [Content(mediaType = MediaType.APPLICATION_JSON, schema = Schema(implementation = SessionResponse::class))],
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
        responseCode = "409", description = "O e-mail já tem conta.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "422", description = "Algum campo está fora da regra; `errors` diz qual e por quê.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "429",
        description = "Cadastros demais nesta rede, com a mesma resposta para e-mail com e sem conta. `limit` diz qual " +
            "limite barrou, o de espera maior. Nada é criado, a conta já aberta continua, e tentar durante a espera não " +
            "a aumenta.",
        headers = [
            Header(
                name = HttpHeaders.RETRY_AFTER, required = true, schema = Schema(type = SchemaType.INTEGER),
                description = "Quantos segundos faltam para poder criar a conta.",
            ),
        ],
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = TooManySignUpsProblem::class))],
    )
    fun create(
        @RequestBody(required = true) request: CreateAccountRequest?,
        @Parameter(hidden = true) @CookieParam(SESSION_COOKIE_NAME) token: String?,
        @Context httpRequest: HttpServerRequest,
    ): Response {
        // Corpo vazio ou "null" chega como nulo, apesar do contrato.
        if (request == null) throw BadRequestException()
        val previousToken = token?.let(::SessionToken)
        val network = httpRequest.clientNetwork()
        return respondTo(createAccount.execute(request.name, request.email, request.password, network, previousToken))
    }

    private fun respondTo(creation: AccountCreation): Response =
        when (creation) {
            is AccountCreation.Created -> creation.openedSession.toResponse()
            is AccountCreation.Refused -> refusedFields(creation.violations)
            AccountCreation.EmailAlreadyUsed -> Problem(
                Response.Status.CONFLICT.statusCode, "E-mail já usado", "Já existe uma conta com este e-mail.",
                listOf(toFieldError(Violation(AccountField.EMAIL, ViolationCode.ALREADY_USED))),
            ).toResponse()
            is AccountCreation.MustWait -> tooManyRequests(TooManySignUpsProblem(creation.limit), creation.remaining)
        }
}
