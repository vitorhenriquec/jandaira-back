package jandaira.accounts.adapters

import io.vertx.core.http.HttpServerRequest
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.GET
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.PUT
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.AccountRoleResult
import jandaira.accounts.application.ChangeAccountRole
import jandaira.accounts.application.ReadAccountRole
import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.RequestedRoleText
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
import java.util.UUID

/**
 * Uma conta e o papel dela, na tela "Mudar papel" do administrador. O identificador é lido como texto: quem não pode
 * ver a conta recebe a mesma recusa com um identificador ilegível.
 */
@Path("/v1/accounts/{id}")
class AccountRoleResource(
    private val readAccountRole: ReadAccountRole,
    private val changeAccountRole: ChangeAccountRole,
) {
    @GET
    @Produces(MediaType.APPLICATION_JSON, PROBLEM_JSON)
    @Operation(operationId = "readAccountRole", summary = "Lê uma conta e o papel dela, só para o administrador.")
    @APIResponse(
        responseCode = "200", description = "A conta, com a última mudança de papel dela.",
        content = [Content(mediaType = MediaType.APPLICATION_JSON, schema = Schema(implementation = AccountRoleResponse::class))],
    )
    @APIResponse(
        responseCode = "401", description = "Nenhuma conta aberta neste navegador.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "404",
        description = "A conta aberta não tem o papel de Administrador, ou a conta pedida não existe.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun read(
        @Parameter(schema = Schema(implementation = UUID::class)) @PathParam("id") id: String,
        @Parameter(hidden = true) @CookieParam(SESSION_COOKIE_NAME) token: String?,
    ): Response = respondTo(readAccountRole.execute(token?.let(::SessionToken), id))

    @PUT
    @Path("/role")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON, PROBLEM_JSON)
    @Operation(
        operationId = "changeAccountRole",
        summary = "Dá, troca ou tira o papel de uma conta, só para o administrador. Vale no pedido seguinte da pessoa.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = "Proteção CSRF. Vale qualquer valor, desde que o cabeçalho venha.",
    )
    @APIResponse(
        responseCode = "200",
        description = "A conta já com o papel pedido. Repetir o mesmo pedido dá a mesma resposta, sem mudar de novo.",
        content = [Content(mediaType = MediaType.APPLICATION_JSON, schema = Schema(implementation = AccountRoleResponse::class))],
    )
    @APIResponse(
        responseCode = "400", description = "Falta um campo, ou algum valor não é um dos previstos. A resposta não o repete.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "401", description = "Nenhuma conta aberta neste navegador.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "403", description = "Falta a proteção CSRF.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "404",
        description = "A conta aberta não tem o papel de Administrador, ou a conta pedida não existe.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "409", description = "O papel mudou depois de lastRoleChange. Nada muda; leia a conta de novo.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "422",
        description = "Nada mudou. Em errors, password com REQUIRED ou WRONG é a senha de quem pede, que falta ou não " +
            "confere, e role com LAST_ADMINISTRATOR é a única conta de administrador. Sem errors, a conta não " +
            "confirmou o e-mail, então não pode ter papel. A sessão continua aberta.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "429",
        description = "Muitas senhas erradas, somadas às de entrar. Vale também para a senha certa. A sessão continua " +
            "aberta, e as mudanças sem o papel de Administrador continuam valendo.",
        headers = [
            Header(
                name = HttpHeaders.RETRY_AFTER, required = true, schema = Schema(type = SchemaType.INTEGER),
                description = "Quantos segundos faltam para poder tentar de novo.",
            ),
        ],
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun change(
        @Parameter(schema = Schema(implementation = UUID::class)) @PathParam("id") id: String,
        @RequestBody(required = true) request: ChangeRoleRequest?,
        @Parameter(hidden = true) @CookieParam(SESSION_COOKIE_NAME) token: String?,
        @Context httpRequest: HttpServerRequest,
    ): Response {
        // Corpo vazio ou "null" chega como nulo. É um pedido sem os campos, recusado depois da permissão.
        val text = request?.toText(id) ?: RequestedRoleText(id, role = null, lastChange = null)
        return respondTo(changeAccountRole.execute(token?.let(::SessionToken), text, httpRequest.clientNetwork()))
    }

    private fun respondTo(result: AccountRoleResult): Response = when (result) {
        is AccountRoleResult.Found ->
            Response.ok(AccountRoleResponse(result.account)).header(HttpHeaders.CACHE_CONTROL, "no-store").build()
        AccountRoleResult.NoSession -> noSession()
        AccountRoleResult.NotAdministrator, AccountRoleResult.AccountNotFound -> throw NotFoundException()
        AccountRoleResult.UnknownValue -> throw BadRequestException()
        AccountRoleResult.AlreadyChanged -> alreadyChanged()
        AccountRoleResult.EmailNotConfirmed -> emailNotConfirmed()
        AccountRoleResult.PasswordMissing -> refusedPassword(ViolationCode.REQUIRED, "Escreva a sua senha para mudar o papel.")
        AccountRoleResult.PasswordWrong -> refusedPassword(ViolationCode.WRONG, "A senha não está certa. Nada foi mudado.")
        is AccountRoleResult.MustWait -> tooManyPasswords(result.remaining)
        AccountRoleResult.LastAdministrator -> lastAdministrator()
    }

    private fun alreadyChanged(): Response = Problem(
        Response.Status.CONFLICT.statusCode, "O papel já mudou",
        "Outra pessoa já mudou o papel desta conta. Nada foi trocado.",
    ).toResponse()

    private fun emailNotConfirmed(): Response = Problem(
        UNPROCESSABLE_CONTENT, "E-mail não confirmado", "A conta ainda não confirmou o e-mail, então não pode ter papel.",
    ).toResponse()

    /** Nunca um 401: a sessão continua aberta, e o site levaria a pessoa para "Entrar". */
    private fun refusedPassword(code: ViolationCode, detail: String): Response = Problem(
        UNPROCESSABLE_CONTENT, "Senha não confirmada", detail, listOf(toFieldError(Violation(AccountField.PASSWORD, code))),
    ).toResponse()

    private fun lastAdministrator(): Response = Problem(
        UNPROCESSABLE_CONTENT, "Único administrador",
        "Esta é a única conta com o papel de Administrador. Dê o papel a outra pessoa antes de tirar o desta.",
        listOf(toFieldError(Violation(AccountField.ROLE, ViolationCode.LAST_ADMINISTRATOR))),
    ).toResponse()
}
