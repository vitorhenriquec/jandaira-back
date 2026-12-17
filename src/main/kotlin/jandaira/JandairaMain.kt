package jandaira

import io.quarkus.runtime.Quarkus
import io.quarkus.runtime.QuarkusApplication
import io.quarkus.runtime.annotations.QuarkusMain
import jandaira.accounts.adapters.GrantAdministratorCommand

/**
 * Sem argumentos, a aplicação atende até ser desligada, como API ou worker. Com argumentos, roda um comando no
 * servidor, com a mesma imagem e os mesmos segredos, e termina com o código de saída dele.
 */
@QuarkusMain
class JandairaMain(private val grantAdministrator: GrantAdministratorCommand) : QuarkusApplication {
    override fun run(vararg args: String): Int {
        if (args.isEmpty()) {
            Quarkus.waitForExit()
            return 0
        }
        return grantAdministrator.run(args.toList(), System.out)
    }
}
