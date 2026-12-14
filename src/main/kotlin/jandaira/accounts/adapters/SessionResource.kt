package jandaira.accounts.adapters

import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.DELETE
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.CloseSession
import jandaira.accounts.application.ReadSession
import jandaira.accounts.domain.SessionToken
import jandaira.http.CSRF_HEADER
import jandaira.http.PROBLEM_JSON
import jandaira.http.Problem
import org.eclipse.microprofile.openapi.annotations.Operation
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn
import org.eclipse.microprofile.openapi.annotations.media.Content
import org.eclipse.microprofile.openapi.annotations.media.Schema
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse

@Path("/v1/session")
class SessionResource(private val readSession: ReadSession, private val closeSession: CloseSession) {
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
        val name = token?.let { readSession.accountName(SessionToken(it)) }
        val response = if (name == null) Response.noContent() else Response.ok(SessionResponse(name))
        return response.header(HttpHeaders.CACHE_CONTROL, "no-store").build()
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
