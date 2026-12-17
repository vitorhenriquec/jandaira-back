package jandaira.accounts.adapters

import io.restassured.response.Response
import jandaira.Mailbox
import jandaira.MailboxMessage
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.PASSWORD_RESET_COOKIE
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.requestPasswordResetCode
import jandaira.eventually

/** Só as mensagens do código: a conta nova também recebe a de confirmação. */
fun Mailbox.resetMessages(email: String): List<MailboxMessage> = all(email).filter { it.subject == PASSWORD_RESET_SUBJECT }

/** O caminho de "Esqueci a senha" com serviços reais, para os testes da API. */
class PasswordResetSteps(private val accounts: AccountsDatabase, private val hmac: AccountHmac) {
    private val mailbox = Mailbox()

    fun requestsOf(email: String) = accounts.passwordResetRequestsOf(hmac.of(email))

    /**
     * Espera a mensagem número [count] de código para [email] e devolve o código dela. O Mailpit a recebe um pouco
     * antes de o worker marcar o envio, quando o código passa a valer.
     */
    fun receiveCode(email: String, count: Int = 1): String {
        val code = eventually("chegar o código $count") { mailbox.resetMessages(email).takeIf { it.size == count }?.last() }
            .resetCode
        eventually("marcar o envio") { requestsOf(email).count { it.sentAt != null }.takeIf { it == count } }
        return code
    }

    /** Pede o código, espera a mensagem e o confere. */
    fun requestAndReceiveCode(email: String, count: Int = 1): String {
        requestPasswordResetCode(email).then().statusCode(202)
        return receiveCode(email, count)
    }

    /** O valor do cookie da permissão de troca, depois do código certo. */
    fun permissionFor(email: String): String {
        val code = requestAndReceiveCode(email)
        return permissionOf(checkPasswordResetCode(email, code).then().statusCode(204).extract().response())
    }

    fun permissionOf(response: Response): String = checkNotNull(response.cookie(PASSWORD_RESET_COOKIE))
}
