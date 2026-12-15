package jandaira.accounts.adapters

import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.ConfirmEmail
import jandaira.accounts.application.ReadEmailConfirmation
import jandaira.accounts.domain.ConfirmationToken
import jandaira.http.CSRF_HEADER
import jandaira.http.PROBLEM_JSON
import jandaira.http.Problem
import org.eclipse.microprofile.openapi.annotations.Operation
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn
import org.eclipse.microprofile.openapi.annotations.media.Content
import org.eclipse.microprofile.openapi.annotations.media.Schema
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse

private const val GONE_DESCRIPTION =
    "O link não vale mais: usado, vencido, trocado por um mais novo ou desconhecido. A resposta é a mesma nos quatro " +
        "casos e não diz se a conta existe."

/**
 * A página do link de confirmação (AD-31). O código vai no corpo, nunca no endereço, para não chegar ao log do
 * Caddy. Nenhuma das duas rotas abre sessão nem grava cookie.
 */
@Path("/v1/email-confirmation")
class EmailConfirmationResource(
    private val readEmailConfirmation: ReadEmailConfirmation,
    private val confirmEmail: ConfirmEmail,
) {
    @POST
    @Path("/details")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON, PROBLEM_JSON)
    @Operation(
        operationId = "readEmailConfirmation",
        summary = "Mostra o nome e o e-mail da conta do link, sem confirmar nada.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = "Proteção CSRF. Vale qualquer valor, desde que o cabeçalho venha.",
    )
    @APIResponse(
        responseCode = "200", description = "O link vale.",
        content = [
            Content(mediaType = MediaType.APPLICATION_JSON, schema = Schema(implementation = EmailConfirmationDetails::class)),
        ],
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
        responseCode = "410", description = GONE_DESCRIPTION,
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun details(@RequestBody(required = true) request: EmailConfirmationRequest?): Response {
        val contact = readEmailConfirmation.execute(tokenOf(request)) ?: return gone()
        return Response.ok(EmailConfirmationDetails(contact)).header(HttpHeaders.CACHE_CONTROL, "no-store").build()
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(PROBLEM_JSON)
    @Operation(
        operationId = "confirmEmail",
        summary = "Confirma o e-mail da conta do link e gasta o link. Não abre a conta neste navegador.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = "Proteção CSRF. Vale qualquer valor, desde que o cabeçalho venha.",
    )
    @APIResponse(responseCode = "204", description = "E-mail confirmado. O link não vale mais.")
    @APIResponse(
        responseCode = "400", description = "O corpo do pedido não está no formato esperado.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "403", description = "Falta a proteção CSRF.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "410", description = GONE_DESCRIPTION,
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun confirm(@RequestBody(required = true) request: EmailConfirmationRequest?): Response {
        if (!confirmEmail.execute(tokenOf(request))) return gone()
        return Response.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build()
    }

    // Corpo vazio ou "null" chega como nulo, apesar do contrato.
    private fun tokenOf(request: EmailConfirmationRequest?): ConfirmationToken =
        ConfirmationToken((request ?: throw BadRequestException()).code)

    private fun gone(): Response = Problem(
        Response.Status.GONE.statusCode, "Este link não vale mais",
        "Se você já confirmou o e-mail, é só entrar.",
    ).toResponse()
}
