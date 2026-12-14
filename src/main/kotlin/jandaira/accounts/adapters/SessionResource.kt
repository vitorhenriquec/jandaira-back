package jandaira.accounts.adapters

import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.ReadSession
import jandaira.accounts.domain.SessionToken
import org.eclipse.microprofile.openapi.annotations.Operation
import org.eclipse.microprofile.openapi.annotations.media.Content
import org.eclipse.microprofile.openapi.annotations.media.Schema
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse

@Path("/v1/session")
class SessionResource(private val readSession: ReadSession) {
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
}
