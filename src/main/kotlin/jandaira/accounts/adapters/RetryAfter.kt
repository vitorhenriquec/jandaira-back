package jandaira.accounts.adapters

import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.Response
import jandaira.http.Problem
import java.time.Duration

/** Senha errada demais, ao entrar ou com a conta aberta. Uma resposta só: as contagens são as mesmas. */
fun tooManyPasswords(remaining: Duration): Response = tooManyRequests(
    Problem(
        Response.Status.TOO_MANY_REQUESTS.statusCode, "Muitas tentativas",
        "Foram muitas tentativas. Espere os segundos indicados em Retry-After e tente de novo.",
    ),
    remaining,
)

/** Recusa por limite (AD-27), com quantos segundos faltam em `Retry-After`. */
fun tooManyRequests(problem: Problem, remaining: Duration): Response {
    // Para cima: quem volta no segundo indicado já pode.
    val seconds = remaining.plusSeconds(1).minusNanos(1).toSeconds()
    return Response.fromResponse(problem.toResponse()).header(HttpHeaders.RETRY_AFTER, seconds).build()
}
