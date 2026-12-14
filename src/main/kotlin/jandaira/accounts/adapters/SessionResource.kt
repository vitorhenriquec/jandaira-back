package jandaira.accounts.adapters

import io.vertx.core.http.HttpServerRequest
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.DELETE
import jakarta.ws.rs.GET
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.CloseSession
import jandaira.accounts.application.ReadSession
import jandaira.accounts.application.SignIn
import jandaira.accounts.application.SignInResult
import jandaira.accounts.domain.SessionToken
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
import java.time.Duration

@Path("/v1/session")
class SessionResource(
    private val readSession: ReadSession,
    private val signIn: SignIn,
    private val closeSession: CloseSession,
) {
    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "readSession", summary = "Diz quem está com a conta aberta neste navegador.")
    @APIResponse(
        responseCode = "200", description = "Há uma conta aberta.",
        content = [Content(mediaType = MediaType.APPLICATION_JSON, schema = Schema(implementation = SessionResponse::class))],
    )
    @APIResponse(responseCode = "204", description = "Nenhuma conta aberta.")
    fun read(
        // O navegador manda o cookie sozinho; nenhum código do site o lê.
        @Parameter(hidden = true) @CookieParam(SESSION_COOKIE_NAME) token: String?,
    ): Response {
        val session = token?.let { readSession.execute(SessionToken(it)) }
        val response = if (session == null) Response.noContent() else Response.ok(SessionResponse(session))
        return response.header(HttpHeaders.CACHE_CONTROL, "no-store").build()
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON, PROBLEM_JSON)
    @Operation(
        operationId = "signIn",
        summary = "Abre a conta com e-mail e senha, em um cookie, e fecha a que estava aberta neste navegador.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = "Proteção CSRF. Vale qualquer valor, desde que o cabeçalho venha.",
    )
    @APIResponse(
        responseCode = "201", description = "Conta aberta.",
        content = [Content(mediaType = MediaType.APPLICATION_JSON, schema = Schema(implementation = SessionResponse::class))],
    )
    @APIResponse(
        responseCode = "400", description = "O corpo do pedido não está no formato esperado.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "401", description = "O e-mail ou a senha não confere. A resposta não diz qual dos dois.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "403", description = "Falta a proteção CSRF.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "429",
        description = "Muitas entradas erradas com este e-mail nesta rede, ou nesta rede. " +
            "Vale também para a senha certa, e tentar durante a espera não a aumenta.",
        headers = [
            Header(
                name = HttpHeaders.RETRY_AFTER, required = true, schema = Schema(type = SchemaType.INTEGER),
                description = "Quantos segundos faltam para poder tentar de novo.",
            ),
        ],
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun open(
        @RequestBody(required = true) request: SignInRequest?,
        @Parameter(hidden = true) @CookieParam(SESSION_COOKIE_NAME) token: String?,
        @Context httpRequest: HttpServerRequest,
    ): Response {
        // Corpo vazio ou "null" chega como nulo, apesar do contrato.
        if (request == null) throw BadRequestException()
        val previousToken = token?.let(::SessionToken)
        return respondTo(signIn.execute(request.email, request.password, httpRequest.clientNetwork(), previousToken))
    }

    private fun respondTo(result: SignInResult): Response =
        when (result) {
            is SignInResult.Opened -> result.openedSession.toResponse()
            SignInResult.Refused -> refused()
            is SignInResult.MustWait -> mustWait(result.remaining)
        }

    private fun refused(): Response = Problem(
        Response.Status.UNAUTHORIZED.statusCode, "Não foi possível entrar",
        "O e-mail ou a senha não confere. Confira os dois e envie de novo.",
    ).toResponse()

    private fun mustWait(remaining: Duration): Response {
        val problem = Problem(
            Response.Status.TOO_MANY_REQUESTS.statusCode, "Muitas tentativas",
            "Foram muitas tentativas. Espere os segundos indicados em Retry-After e tente de novo.",
        )
        // Para cima: quem volta no segundo indicado já pode entrar.
        val seconds = remaining.plusSeconds(1).minusNanos(1).toSeconds()
        return Response.fromResponse(problem.toResponse()).header(HttpHeaders.RETRY_AFTER, seconds).build()
    }

    @DELETE
    @Operation(operationId = "closeSession", summary = "Fecha a conta neste navegador e apaga o cookie da sessão.")
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = "Proteção CSRF. Vale qualquer valor, desde que o cabeçalho venha.",
    )
    @APIResponse(responseCode = "204", description = "Nenhuma conta aberta, mesmo que a sessão já tivesse acabado.")
    @APIResponse(
        responseCode = "403", description = "Falta a proteção CSRF. A sessão continua aberta.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun close(@Parameter(hidden = true) @CookieParam(SESSION_COOKIE_NAME) token: String?): Response {
        token?.let { closeSession.execute(SessionToken(it)) }
        return Response.noContent()
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .cookie(expiredSessionCookie())
            .build()
    }
}
