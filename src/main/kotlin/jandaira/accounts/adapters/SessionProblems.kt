package jandaira.accounts.adapters

import jakarta.ws.rs.core.Response
import jandaira.http.Problem

/** A mesma recusa em toda rota que precisa de uma conta aberta. */
fun noSession(): Response = Problem(
    Response.Status.UNAUTHORIZED.statusCode, "Nenhuma conta aberta", "Entre de novo para continuar.",
).toResponse()
