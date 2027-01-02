package jandaira

import org.eclipse.microprofile.config.ConfigProvider
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Mensagem como o Mailpit a recebeu. */
class MailboxMessage(private val json: JsonNode) {
    val subject: String get() = json.path("Subject").asString()
    val fromName: String get() = json.path("From").path("Name").asString()
    val fromAddress: String get() = json.path("From").path("Address").asString()
    val to: List<String> get() = json.path("To").values().map { it.path("Address").asString() }
    val text: String get() = json.path("Text").asString()
    val html: String get() = json.path("HTML").asString()

    /** O endereço do link, tirado do texto puro. */
    val link: String get() = checkNotNull(LINK.find(text)) { "a mensagem não tem link: $subject" }.value

    /** O código do link, que vem depois do `#`. */
    val code: String get() = link.substringAfter('#')

    /** O código de troca de senha, da linha própria dele no texto puro, como "482 913", sem o espaço. */
    val resetCode: String get() =
        checkNotNull(RESET_CODE.find(text)) { "a mensagem não tem código: $subject" }.groupValues.drop(1).joinToString("")

    private companion object {
        val LINK = Regex("""https?://\S+/confirmar-email#\S+""")
        val RESET_CODE = Regex("""(?m)^(\d{3}) (\d{3})\r?$""")
    }
}

/** A caixa de teste: lê pela API do Mailpit o que o worker enviou e faz o SMTP recusar, como um servidor fora do ar. */
class Mailbox {
    private val address = ConfigProvider.getConfig().getValue(MAILBOX_ADDRESS, String::class.java)
    private val client = HttpClient.newHttpClient()
    private val json = ObjectMapper()

    /** Quantas mensagens chegaram para [email]. */
    fun count(email: String): Int = search(email).size

    /** Espera a primeira mensagem para [email] e a devolve. */
    fun first(email: String, timeout: Duration = Duration.ofSeconds(60)): MailboxMessage {
        val id = eventually("chegar mensagem ao Mailpit", timeout) { search(email).lastOrNull() }
        return MailboxMessage(get("/api/v1/message/$id"))
    }

    /** Todas as mensagens para [email], da mais velha para a mais nova. */
    fun all(email: String): List<MailboxMessage> = search(email).reversed().map { MailboxMessage(get("/api/v1/message/$it")) }

    /** As mensagens para [email] com este assunto: a conta criada pela API também recebe a de confirmação. */
    fun allWith(subject: String, email: String): List<MailboxMessage> = all(email).filter { it.subject == subject }

    fun refuseRecipients(refuse: Boolean) {
        val probability = if (refuse) 100 else 0
        send(HttpRequest.newBuilder(URI("$address/api/v1/chaos")).header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString("""{"Recipient":{"ErrorCode":451,"Probability":$probability}}""")))
    }

    // O Mailpit devolve da mais nova para a mais velha.
    private fun search(email: String): List<String> {
        val query = URLEncoder.encode("to:\"$email\"", Charsets.UTF_8)
        return get("/api/v1/search?query=$query").path("messages").values().map { it.path("ID").asString() }
    }

    private fun get(path: String): JsonNode = json.readTree(send(HttpRequest.newBuilder(URI("$address$path")).GET()))

    private fun send(request: HttpRequest.Builder): String {
        val response = client.send(request.build(), HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) { "O Mailpit respondeu ${response.statusCode()}: ${response.body()}" }
        return response.body()
    }
}
