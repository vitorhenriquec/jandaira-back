package jandaira.http

import jakarta.ws.rs.core.Response
import org.eclipse.microprofile.openapi.annotations.media.Schema

const val PROBLEM_JSON = "application/problem+json"

/**
 * Formato único de erro da API, da RFC 9457. Nunca repete o que a pessoa enviou. Uma resposta que precisa de mais um
 * campo o acrescenta em uma classe própria, para os outros erros não o trazerem vazio.
 */
@Schema(name = "Problem")
open class Problem(
    @get:Schema(required = true) val status: Int,
    @get:Schema(required = true) val title: String,
    @get:Schema(required = true, description = "O que fazer, em palavras.") val detail: String,
    @get:Schema(required = true, description = "Vazio quando o erro não é de um campo.")
    val errors: List<FieldError> = emptyList(),
) {
    fun toResponse(): Response = Response.status(status).type(PROBLEM_JSON)
        .header("Cache-Control", "no-store").entity(this).build()
}

@Schema(name = "FieldError")
class FieldError(
    @get:Schema(required = true, examples = ["password"]) val field: String,
    @get:Schema(required = true, examples = ["MISSING_UPPERCASE"]) val code: String,
)
