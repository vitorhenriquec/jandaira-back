package jandaira.accounts.adapters

import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.AccountCreation
import jandaira.accounts.application.CreateAccount
import jandaira.accounts.domain.AccountField
import jandaira.accounts.domain.Violation
import jandaira.accounts.domain.ViolationCode
import jandaira.http.CSRF_HEADER
import jandaira.http.FieldError
import jandaira.http.PROBLEM_JSON
import jandaira.http.Problem
import org.eclipse.microprofile.openapi.annotations.Operation
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn
import org.eclipse.microprofile.openapi.annotations.media.Content
import org.eclipse.microprofile.openapi.annotations.media.Schema
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse

private const val UNPROCESSABLE_CONTENT = 422

@Path("/v1/accounts")
class AccountResource(private val createAccount: CreateAccount) {
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON, PROBLEM_JSON)
    @Operation(operationId = "createAccount", summary = "Cria a conta e abre a sessão, em um cookie.")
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
    fun create(@RequestBody(required = true) request: CreateAccountRequest?): Response {
        // Corpo vazio ou "null" chega como nulo, apesar do contrato.
        if (request == null) throw BadRequestException()
        return respondTo(createAccount.execute(request.name, request.email, request.password))
    }

    private fun respondTo(creation: AccountCreation): Response =
        when (creation) {
            is AccountCreation.Created -> created(creation)
            is AccountCreation.Refused -> Problem(
                UNPROCESSABLE_CONTENT, "Confira os campos", "Corrija os campos indicados e envie de novo.",
                creation.violations.map(::toFieldError),
            ).toResponse()
            AccountCreation.EmailAlreadyUsed -> Problem(
                Response.Status.CONFLICT.statusCode, "E-mail já usado", "Já existe uma conta com este e-mail.",
                listOf(toFieldError(Violation(AccountField.EMAIL, ViolationCode.ALREADY_USED))),
            ).toResponse()
        }

    private fun created(creation: AccountCreation.Created): Response =
        Response.status(Response.Status.CREATED)
            .type(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .cookie(sessionCookie(creation.sessionToken))
            .entity(SessionResponse(creation.accountName))
            .build()

    private fun toFieldError(violation: Violation) =
        FieldError(violation.field.name.lowercase(), violation.code.name)
}
