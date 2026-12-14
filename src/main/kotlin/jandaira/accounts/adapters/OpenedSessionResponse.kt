package jandaira.accounts.adapters

import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jandaira.accounts.application.OpenedSession

/** A mesma resposta para quem cria a conta e para quem entra: o código da sessão vai só no cookie. */
fun OpenedSession.toResponse(): Response =
    Response.status(Response.Status.CREATED)
        .type(MediaType.APPLICATION_JSON)
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .cookie(sessionCookie(token))
        .entity(SessionResponse(session))
        .build()
