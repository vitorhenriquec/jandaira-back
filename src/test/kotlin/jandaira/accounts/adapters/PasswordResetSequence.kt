package jandaira.accounts.adapters

import io.restassured.response.Response
import jandaira.accounts.ManualClock
import jandaira.accounts.checkPasswordResetCode
import jandaira.accounts.newNetwork
import jandaira.accounts.requestPasswordResetCode
import java.time.Duration

/** Tem 6 caracteres e não é número: nenhum sorteio o acerta. */
const val NEVER_THE_CODE = "abcdef"

/**
 * Uma sequência fixa de pedidos e códigos errados. A resposta esperada é uma só, com ou sem conta, com o worker ligado
 * ou parado: ela só depende dos pedidos e dos erros do e-mail (E01-REQ-41).
 */
class PasswordResetSequence(private val clock: ManualClock) {
    private val network = newNetwork()

    /** [afterRequest] roda depois de cada pedido aceito, para o teste esperar, ou não, o worker. */
    fun run(email: String, afterRequest: (Int) -> Unit = {}): List<Response> = buildList {
        add(requestPasswordResetCode(email, network))
        afterRequest(1)
        add(requestPasswordResetCode(email, network))
        repeat(6) { add(checkPasswordResetCode(email, NEVER_THE_CODE)) }
        clock.advance(Duration.ofMinutes(1))
        add(requestPasswordResetCode(email, network))
        afterRequest(2)
        add(checkPasswordResetCode(email, NEVER_THE_CODE))
        clock.advance(Duration.ofMinutes(16))
        add(checkPasswordResetCode(email, NEVER_THE_CODE))
    }

    companion object {
        /** O estado de cada resposta e, quando há, o que ela conta: o limite ou as tentativas que restam. */
        val EXPECTED = listOf(
            "202", "429 MINUTE 60", "422 4", "422 3", "422 2", "422 1", "410", "410", "202", "422 4", "422 3",
        )

        fun summaryOf(response: Response): String = when (response.statusCode) {
            422 -> "422 ${response.path<Int>("remainingAttempts")}"
            429 -> "429 ${response.path<String>("limit")} ${response.header("Retry-After")}"
            else -> response.statusCode.toString()
        }
    }
}
