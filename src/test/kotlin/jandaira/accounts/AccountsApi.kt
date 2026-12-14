package jandaira.accounts

import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import io.restassured.response.Response
import java.util.UUID

const val SESSION_COOKIE = "__Host-jandaira-session"
const val VALID_PASSWORD = "Bola#73fim"

fun newEmail() = "ana-${UUID.randomUUID()}@exemplo.com"

/** Envia o cadastro como o site faz, com a proteção CSRF. */
fun createAccount(
    name: String? = "Ana Souza",
    email: String? = newEmail(),
    password: String? = VALID_PASSWORD,
): Response = given().header("X-Jandaira-Request", "1").contentType(ContentType.JSON)
    .body(mapOf("name" to name, "email" to email, "password" to password))
    .post("/api/v1/accounts")

fun readSession(token: String? = null): Response {
    val request = given()
    if (token != null) request.cookie(SESSION_COOKIE, token)
    return request.get("/api/v1/session")
}

/** Envia a saída como o site faz, com a proteção CSRF. */
fun closeSession(token: String? = null): Response {
    val request = given().header("X-Jandaira-Request", "1")
    if (token != null) request.cookie(SESSION_COOKIE, token)
    return request.delete("/api/v1/session")
}
