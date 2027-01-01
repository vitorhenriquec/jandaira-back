package jandaira.http

import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.Response
import org.jboss.logging.Logger
import org.jboss.resteasy.reactive.server.ServerExceptionMapper
import tools.jackson.core.JacksonException
import tools.jackson.databind.exc.MismatchedInputException

private val LOG = Logger.getLogger(ProblemMappers::class.java)

/** Transforma qualquer erro em `problem+json`, sem mostrar detalhe interno nem o que foi enviado. */
class ProblemMappers {
    // A mensagem do leitor de JSON pode repetir um pedaço do que foi enviado; por isso nem vai para o log.
    @ServerExceptionMapper
    fun unreadableBody(@Suppress("UNUSED_PARAMETER") exception: JacksonException): Response =
        problemOf(Response.Status.BAD_REQUEST.statusCode)

    /** O Quarkus tem um tratamento próprio para este tipo, que só outro do mesmo tipo substitui. */
    @ServerExceptionMapper
    fun unexpectedBody(exception: MismatchedInputException): Response = unreadableBody(exception)

    @ServerExceptionMapper
    fun refusedRequest(exception: WebApplicationException): Response {
        val status = exception.response.status
        return if (status >= 500) unexpectedFailure(exception) else problemOf(status)
    }

    @ServerExceptionMapper
    fun unexpectedFailure(exception: Throwable): Response {
        LOG.error("Falha inesperada ao atender um pedido", exception)
        return problemOf(Response.Status.INTERNAL_SERVER_ERROR.statusCode)
    }

    private fun problemOf(status: Int): Response {
        val title = Response.Status.fromStatusCode(status)?.reasonPhrase ?: "Erro"
        val detail = when (status) {
            404 -> "Este endereço não existe na API."
            in 400..499 -> "O pedido não está no formato esperado. Confira o contrato da API."
            else -> "A Jandaira não conseguiu atender agora. Tente de novo em alguns minutos."
        }
        return Problem(status, title, detail).toResponse()
    }
}
