package jandaira.accounts.adapters

import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.ConfirmEmail
import jandaira.accounts.application.ConfirmationRequestResult
import jandaira.accounts.application.ReadEmailConfirmation
import jandaira.accounts.application.ReadSession
import jandaira.accounts.application.RequestConfirmationEmail
import jandaira.accounts.domain.ConfirmationToken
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

private const val GONE_DESCRIPTION =
    "O link não vale mais: usado, vencido, trocado por um mais novo ou desconhecido. A resposta é a mesma nos quatro " +
        "casos e não diz se a conta existe."

/**
 * A página do link de confirmação (AD-31) e o pedido de outra mensagem. O código vai no corpo, nunca no endereço,
 * para não chegar ao log do Caddy. Nenhuma das rotas abre sessão nem grava cookie.
 */
@Path("/v1/email-confirmation")
class EmailConfirmationResource(
    private val readEmailConfirmation: ReadEmailConfirmation,
    private val confirmEmail: ConfirmEmail,
    private val readSession: ReadSession,
    private val requestConfirmationEmail: RequestConfirmationEmail,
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

    @POST
    @Path("/requests")
    @Produces(PROBLEM_JSON)
    @Operation(
        operationId = "requestConfirmationEmail",
        summary = "Pede outra mensagem de confirmação para o e-mail da conta aberta neste navegador.",
    )
    @Parameter(
        name = CSRF_HEADER, `in` = ParameterIn.HEADER, required = true, schema = Schema(implementation = String::class),
        description = "Proteção CSRF. Vale qualquer valor, desde que o cabeçalho venha.",
    )
    @APIResponse(
        responseCode = "202",
        description = "Pedido aceito. A mensagem sai em seguida, com um link novo, e o link anterior deixa de valer.",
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
        responseCode = "409", description = "O e-mail da conta já está confirmado. Nenhuma mensagem sai.",
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    @APIResponse(
        responseCode = "429",
        description = "Pedidos demais para este e-mail: 1 por minuto, 5 por hora e 10 por dia, contando a mensagem " +
            "do cadastro. O pedido recusado não conta.",
        headers = [
            Header(
                name = HttpHeaders.RETRY_AFTER, required = true, schema = Schema(type = SchemaType.INTEGER),
                description = "Quantos segundos faltam para poder pedir de novo.",
            ),
        ],
        content = [Content(mediaType = PROBLEM_JSON, schema = Schema(implementation = Problem::class))],
    )
    fun request(@Parameter(hidden = true) @CookieParam(SESSION_COOKIE_NAME) token: String?): Response {
        val session = token?.let { readSession.execute(SessionToken(it)) } ?: return noSession()
        return when (val result = requestConfirmationEmail.execute(session)) {
            ConfirmationRequestResult.Accepted -> accepted()
            ConfirmationRequestResult.AlreadyConfirmed -> alreadyConfirmed()
            is ConfirmationRequestResult.MustWait -> mustWait(result)
        }
    }

    // Corpo vazio ou "null" chega como nulo, apesar do contrato.
    private fun tokenOf(request: EmailConfirmationRequest?): ConfirmationToken =
        ConfirmationToken((request ?: throw BadRequestException()).code)

    private fun accepted(): Response = Response.accepted().header(HttpHeaders.CACHE_CONTROL, "no-store").build()

    private fun noSession(): Response = Problem(
        Response.Status.UNAUTHORIZED.statusCode, "Nenhuma conta aberta", "Entre de novo para continuar.",
    ).toResponse()

    private fun alreadyConfirmed(): Response = Problem(
        Response.Status.CONFLICT.statusCode, "E-mail já confirmado", "O e-mail desta conta já está confirmado.",
    ).toResponse()

    private fun mustWait(result: ConfirmationRequestResult.MustWait): Response = tooManyRequests(
        Problem(
            Response.Status.TOO_MANY_REQUESTS.statusCode, "Muitos pedidos",
            "Espere os segundos indicados em Retry-After para pedir outra mensagem. Olhe também a caixa de spam.",
        ),
        result.remaining,
    )

    private fun gone(): Response = Problem(
        Response.Status.GONE.statusCode, "Este link não vale mais",
        "Se você já confirmou o e-mail, é só entrar.",
    ).toResponse()
}
