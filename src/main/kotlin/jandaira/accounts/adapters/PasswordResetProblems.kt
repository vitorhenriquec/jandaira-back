package jandaira.accounts.adapters

import jakarta.ws.rs.core.Response
import jandaira.accounts.domain.ResetCodeLimit
import jandaira.http.Problem
import org.eclipse.microprofile.openapi.annotations.media.Schema

/** Código errado, com ou sem conta para o e-mail. */
@Schema(name = "WrongResetCodeProblem")
class WrongResetCodeProblem(
    @get:Schema(required = true, description = "Quantas tentativas restam para o mesmo código, de 4 a 1.")
    val remainingAttempts: Int,
) : Problem(UNPROCESSABLE_CONTENT, "Código inválido", "Confira os 6 números da mensagem mais nova.")

/** Pedidos de código demais. */
@Schema(name = "TooManyResetCodesProblem")
class TooManyResetCodesProblem(
    @get:Schema(
        required = true,
        description = "O limite que barrou: 1 por minuto (MINUTE) ou 5 por hora e 10 por dia (EMAIL), para o mesmo " +
            "e-mail; ou 60 por hora na mesma rede (NETWORK).",
    )
    val limit: ResetCodeLimit,
) : Problem(
    Response.Status.TOO_MANY_REQUESTS.statusCode, "Muitos pedidos",
    "Espere os segundos indicados em Retry-After para pedir outro código.",
)
