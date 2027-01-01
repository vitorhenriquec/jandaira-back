package jandaira.accounts

import io.restassured.RestAssured
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import io.restassured.response.Response
import io.restassured.specification.RequestSpecification
import jandaira.Mailbox
import jandaira.eventually
import tools.jackson.databind.ObjectMapper
import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import kotlin.random.Random

const val SESSION_COOKIE = "__Host-jandaira-session"
const val PASSWORD_RESET_COOKIE = "__Host-jandaira-password-reset"
const val VALID_PASSWORD = "Bola#73fim"

fun newEmail() = "ana-${UUID.randomUUID()}@exemplo.com"

/** Cada teste dos limites usa a própria rede, para os erros de um não barrarem o outro. */
fun newNetwork() = "10.${Random.nextInt(256)}.${Random.nextInt(256)}.${Random.nextInt(1, 255)}"

/**
 * Envia o cadastro como o site faz, com a proteção CSRF. O endereço é o que o Caddy escreveria; sem um, cada cadastro
 * sai de uma rede nova, para os testes não gastarem o limite de contas uns dos outros.
 */
fun createAccount(
    name: String? = "Ana Souza",
    email: String? = newEmail(),
    password: String? = VALID_PASSWORD,
    token: String? = null,
    address: String = newNetwork(),
): Response = send(
    "/api/v1/accounts", mapOf("name" to name, "email" to email, "password" to password), token,
    given().header("X-Forwarded-For", address),
)

/** Envia o cadastro sem passar pelo Caddy: sai de outro endereço, com um X-Forwarded-For inventado. */
fun createAccountAroundCaddy(email: String, inventedAddress: String): HttpResponse<String> = sendAroundCaddy(
    "/api/v1/accounts", """{"name":"Ana Souza","email":"$email","password":"$VALID_PASSWORD"}""", inventedAddress,
)

/**
 * Envia a entrada como o site faz. O código é o da conta que já estava aberta neste navegador, e o endereço,
 * o que o Caddy escreveria.
 */
fun signIn(
    email: String?,
    password: String? = VALID_PASSWORD,
    token: String? = null,
    address: String? = null,
): Response {
    val request = if (address == null) given() else given().header("X-Forwarded-For", address)
    return send("/api/v1/session", mapOf("email" to email, "password" to password), token, request)
}

/** Envia a entrada sem passar pelo Caddy: sai de outro endereço, com um X-Forwarded-For inventado. */
fun signInAroundCaddy(email: String, password: String, inventedAddress: String): HttpResponse<String> =
    sendAroundCaddy("/api/v1/session", """{"email":"$email","password":"$password"}""", inventedAddress)

private fun sendAroundCaddy(path: String, json: String, inventedAddress: String): HttpResponse<String> {
    val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${RestAssured.port}$path"))
        .header("X-Forwarded-For", inventedAddress)
        .header("X-Jandaira-Request", "1").header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json))
    return HttpClient.newBuilder().localAddress(InetAddress.ofLiteral("127.0.0.2")).build().use {
        it.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }
}

private fun send(
    path: String,
    body: Map<String, String?>,
    token: String?,
    request: RequestSpecification = given(),
): Response {
    request.header("X-Jandaira-Request", "1").contentType(ContentType.JSON).body(body)
    if (token != null) request.cookie(SESSION_COOKIE, token)
    return request.post(path)
}

/**
 * Cria a conta e confirma o e-mail pelo link da mensagem, como a pessoa faz. Devolve o código da sessão que o
 * cadastro abriu.
 */
fun createConfirmedAccount(accounts: AccountsDatabase, email: String = newEmail()): String {
    val token = createAccount(email = email).cookie(SESSION_COOKIE)
    val code = Mailbox().first(email).code
    // O Mailpit recebe a mensagem um pouco antes de o worker marcar o envio, quando o link passa a valer.
    eventually("marcar o envio") { accounts.confirmationOf(email)?.expiresAt }
    confirmEmail(code).then().statusCode(204)
    return token
}

/** Pede o nome e o e-mail da conta do link, como a página do link faz: o código vai no corpo. */
fun readEmailConfirmation(code: String?, token: String? = null): Response =
    send("/api/v1/email-confirmation/details", mapOf("code" to code), token)

/** Confirma o e-mail, como o botão da página do link faz. */
fun confirmEmail(code: String?, token: String? = null): Response =
    send("/api/v1/email-confirmation", mapOf("code" to code), token)

/** Pede outra mensagem de confirmação, como o botão "Enviar a mensagem de novo" faz: sem corpo, com o cookie. */
fun requestConfirmationEmail(token: String? = null): Response {
    val request = given().header("X-Jandaira-Request", "1")
    if (token != null) request.cookie(SESSION_COOKIE, token)
    return request.post("/api/v1/email-confirmation/requests")
}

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

/**
 * Pede o código de troca de senha, como "Enviar o código" faz: o e-mail vai no corpo. O endereço é o que o Caddy
 * escreveria; sem um, cada pedido sai de uma rede nova, para os testes não gastarem o limite da rede uns dos outros.
 */
fun requestPasswordResetCode(email: String?, address: String = newNetwork()): Response = send(
    "/api/v1/password-reset/requests", mapOf("email" to email), null, given().header("X-Forwarded-For", address),
)

/** Pede o código sem passar pelo Caddy: sai de outro endereço, com um X-Forwarded-For inventado. */
fun requestPasswordResetCodeAroundCaddy(email: String, inventedAddress: String): HttpResponse<String> =
    sendAroundCaddy("/api/v1/password-reset/requests", """{"email":"$email"}""", inventedAddress)

/** Confere o código, como "Continuar" faz: o e-mail e o código vão no corpo. */
fun checkPasswordResetCode(email: String?, code: String?): Response =
    send("/api/v1/password-reset/code", mapOf("email" to email, "code" to code), null)

/** Troca a senha com a permissão do cookie, como "Trocar a senha" faz, no navegador que pode ter uma sessão aberta. */
fun changePasswordByCode(password: String?, permission: String?, token: String? = null): Response {
    val request = given()
    if (permission != null) request.cookie(PASSWORD_RESET_COOKIE, permission)
    return send("/api/v1/password-reset/password", mapOf("password" to password), token, request)
}

/** Pede a lista de usuários, como a tela do administrador faz. */
fun listAccounts(token: String? = null, vararg parameters: Pair<String, Any>): Response {
    val request = given().queryParams(parameters.toMap())
    if (token != null) request.cookie(SESSION_COOKIE, token)
    return request.get("/api/v1/accounts")
}

/** Lê uma conta, como a tela "Mudar papel" faz ao abrir. */
fun readAccountRole(token: String?, account: String): Response {
    val request = given()
    if (token != null) request.cookie(SESSION_COOKIE, token)
    return request.get("/api/v1/accounts/{id}", account)
}

/**
 * Troca o papel, como a tela "Mudar papel" e "Desfazer" fazem. [lastRoleChange] é a última mudança que a tela viu. Sem
 * [password], o campo nem vai.
 */
fun changeRole(
    token: String?,
    account: String,
    role: String?,
    lastRoleChange: String?,
    password: String? = null,
    address: String? = null,
): Response {
    val fields = mapOf("role" to role, "lastRoleChange" to lastRoleChange)
    val body = if (password == null) fields else fields + ("password" to password)
    return sendRoleChange(token, account, ObjectMapper().writeValueAsString(body), address)
}

/** Envia à troca de papel o corpo [json], como ele é. [address] é o que o Caddy escreveria. */
fun sendRoleChange(token: String?, account: String, json: String, address: String? = null): Response {
    val request = given().header("X-Jandaira-Request", "1").contentType(ContentType.JSON).body(json)
    if (address != null) request.header("X-Forwarded-For", address)
    if (token != null) request.cookie(SESSION_COOKIE, token)
    return request.put("/api/v1/accounts/{id}/role", account)
}

/** Cria uma conta com o papel de Administrador e devolve o código da sessão dela. */
fun createAdministrator(accounts: AccountsDatabase, email: String = newEmail()): String {
    val token = createAccount(name = "Vitor", email = email).cookie(SESSION_COOKIE)
    accounts.changeRole(email, "ADMINISTRATOR")
    return token
}

/** Tudo o que a resposta diz: estado, cabeçalhos, menos a data, e corpo. */
fun wholeAnswer(response: Response) = listOf(
    response.statusLine,
    response.headers.filter { it.name != "Date" }.map { "${it.name}: ${it.value}" },
    response.body.asString(),
)
