package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.GRANT_ADMINISTRATOR_COMMAND
import jandaira.accounts.application.GrantAdministratorResult
import jandaira.accounts.application.GrantAdministratorResult.AccountNotFound
import jandaira.accounts.application.GrantAdministratorResult.AlreadyAdministrator
import jandaira.accounts.application.GrantAdministratorResult.EmailNotConfirmed
import jandaira.accounts.application.GrantAdministratorResult.Granted
import jandaira.accounts.application.GrantFirstAdministrator
import java.io.PrintStream

private const val SUCCESS = 0
private const val REFUSED = 1
private const val WRONG_USAGE = 2

private const val USAGE = "Uso: $GRANT_ADMINISTRATOR_COMMAND <e-mail>\n" +
    "Dá o papel de Administrador à conta com este e-mail, que precisa estar confirmado."

/**
 * `grant-administrator <e-mail>`, rodado no servidor (AD-16). Nunca pede senha, e nenhuma mensagem traz o e-mail:
 * a saída pode ir para um log.
 */
@ApplicationScoped
class GrantAdministratorCommand(private val grantFirstAdministrator: GrantFirstAdministrator) {
    /** Devolve o código de saída do processo. */
    fun run(arguments: List<String>, output: PrintStream): Int {
        if (arguments.size != 2 || arguments.first() != GRANT_ADMINISTRATOR_COMMAND) {
            output.println(USAGE)
            return WRONG_USAGE
        }
        val (message, exitCode) = describe(grantFirstAdministrator.execute(arguments.last()))
        output.println(message)
        return exitCode
    }

    private fun describe(result: GrantAdministratorResult): Pair<String, Int> =
        when (result) {
            Granted -> "Pronto: a conta agora tem o papel de Administrador." to SUCCESS
            AlreadyAdministrator -> "Nada mudou: a conta já tem o papel de Administrador." to SUCCESS
            EmailNotConfirmed ->
                "Recusado: a conta ainda não confirmou o e-mail. Nenhum papel mudou." to REFUSED
            AccountNotFound ->
                "Recusado: nenhuma conta tem este e-mail. Confira o endereço. Nenhum papel mudou." to REFUSED
        }
}
