package jandaira.accounts.adapters

import jakarta.ws.rs.core.Response
import jandaira.accounts.domain.SignUpLimit
import jandaira.http.Problem
import org.eclipse.microprofile.openapi.annotations.media.Schema

/** Cadastros demais na mesma rede. Igual para e-mail com e sem conta. */
@Schema(name = "TooManySignUpsProblem")
class TooManySignUpsProblem(
    @get:Schema(
        required = true,
        description = "O limite que barrou a rede: 60 contas criadas em 1 hora (ACCOUNTS) ou 20 respostas \"já existe " +
            "uma conta\" em 15 minutos (USED_EMAILS).",
    )
    val limit: SignUpLimit,
) : Problem(
    Response.Status.TOO_MANY_REQUESTS.statusCode, "Muitos cadastros",
    "Espere os segundos indicados em Retry-After para criar a conta.",
)
