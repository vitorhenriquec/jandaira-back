package jandaira.http

import jakarta.ws.rs.HttpMethod
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.container.ContainerRequestFilter
import jakarta.ws.rs.container.PreMatching
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.Provider

const val CSRF_HEADER = "X-Jandaira-Request"

private val METHODS_THAT_ONLY_READ = setOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS)

/**
 * Recusa envio sem o cabeçalho próprio da Jandaira. Outro site consegue fazer o navegador enviar um
 * formulário com o cookie, mas só manda um cabeçalho próprio com CORS, que fica desligado.
 */
@Provider
@PreMatching
class CsrfFilter : ContainerRequestFilter {
    override fun filter(request: ContainerRequestContext) {
        if (request.method in METHODS_THAT_ONLY_READ) return
        if (!request.getHeaderString(CSRF_HEADER).isNullOrBlank()) return
        request.abortWith(
            Problem(
                Response.Status.FORBIDDEN.statusCode, "Envio recusado",
                "O pedido não veio do site da Jandaira. Abra a Jandaira e tente de novo.",
            ).toResponse(),
        )
    }
}
