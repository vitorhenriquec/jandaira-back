package jandaira.accounts.adapters

import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.GET
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.QueryParam
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.ListAccounts
import jandaira.accounts.application.ListAccountsResult
import jandaira.accounts.domain.AccountOrder
import jandaira.accounts.domain.AccountQueryText
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.SessionToken
import jandaira.http.PROBLEM_JSON
import jandaira.http.Problem
import org.eclipse.microprofile.openapi.annotations.Operation
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType
import org.eclipse.microprofile.openapi.annotations.media.Content
import org.eclipse.microprofile.openapi.annotations.media.Schema
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse

/**
 * A lista de usuários do administrador. Os parâmetros são lidos como texto: um número ilegível viraria 404 antes de
 * chegar aqui, a mesma resposta de quem não pode ver a lista.
 */
@Path("/v1/accounts")
class AccountListResource(private val listAccounts: ListAccounts) {
    @GET
    @Produces(MediaType.APPLICATION_JSON, PROBLEM_JSON)
    @Operation(operationId = "listAccounts", summary = "Lista as contas, só para o administrador.")
    @APIResponse(
        responseCode = "200", description = "As contas da página pedida. O identificador desempata a ordem.",
        content = [Content(mediaType = MediaType.APPLICATION_JSON, schema = Schema(implementation = AccountPageResponse::class))],
    )
    @APIResponse(
        responseCode = "400", description = "Algum parâmetro tem um valor não previsto. A resposta não o repete.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "401", description = "Nenhuma conta aberta neste navegador.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "404", description = "A conta aberta não tem o papel de Administrador.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun list(
        @Parameter(
            required = false,
            description = "Partes do nome ou do e-mail, sem diferença de acento ou maiúscula. A conta precisa ter todas.",
            schema = Schema(type = SchemaType.STRING, maxLength = 254),
        )
        @QueryParam("search") search: String?,
        @Parameter(
            required = false,
            description = "Só as contas com este papel.",
            schema = Schema(implementation = Role::class),
        )
        @QueryParam("role") role: String?,
        @Parameter(required = false, schema = Schema(implementation = AccountOrder::class, defaultValue = "NAME_ASC"))
        @QueryParam("sort") sort: String?,
        @Parameter(
            required = false,
            description = "A primeira página é a 0.",
            schema = Schema(type = SchemaType.INTEGER, minimum = "0", defaultValue = "0"),
        )
        @QueryParam("page") page: String?,
        @Parameter(
            required = false,
            schema = Schema(type = SchemaType.INTEGER, minimum = "1", maximum = "100", defaultValue = "20"),
        )
        @QueryParam("size") size: String?,
        @Parameter(hidden = true) @CookieParam(SESSION_COOKIE_NAME) token: String?,
    ): Response =
        respondTo(listAccounts.execute(token?.let(::SessionToken), AccountQueryText(search, role, sort, page, size)))

    private fun respondTo(result: ListAccountsResult): Response = when (result) {
        is ListAccountsResult.Listed ->
            Response.ok(AccountPageResponse(result.page)).header(HttpHeaders.CACHE_CONTROL, "no-store").build()
        ListAccountsResult.NoSession -> noSession()
        ListAccountsResult.NotAdministrator -> throw NotFoundException()
        ListAccountsResult.UnknownValue -> throw BadRequestException()
    }
}
