package jandaira

import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.QuarkusTestProfile.TestResourceEntry
import io.quarkus.test.junit.TestProfile
import io.quarkus.test.junit.main.Launch
import io.quarkus.test.junit.main.LaunchResult
import io.quarkus.test.junit.main.QuarkusMainTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private const val CONFIRMED = "ana.confirmada@exemplo.com"
private const val UNCONFIRMED = "bia.sem.confirmar@exemplo.com"
private const val MISSING = "ninguem@exemplo.com"

/**
 * Cada lançamento sobe serviços novos, com um banco vazio. Uma migração só de teste cria uma conta confirmada e
 * outra sem confirmar.
 */
class CommandLine : QuarkusTestProfile {
    override fun getConfigOverrides() = mapOf("quarkus.flyway.locations" to "db/migration,db/command")

    override fun testResources() = listOf(TestResourceEntry(ServicesTestResource::class.java))
}

/**
 * O comando no servidor, lançado como `java -jar quarkus-run.jar grant-administrator <e-mail>`. A conta que já é
 * administradora fica em `GrantAdministratorCommandTest`, que roda o mesmo comando sem reiniciar a aplicação.
 */
@QuarkusMainTest
@TestProfile(CommandLine::class)
class JandairaMainTest {
    @Test
    @Launch(value = ["grant-administrator", CONFIRMED], exitCode = 0)
    fun `gives the role to a confirmed account and ends with exit 0`(result: LaunchResult) {
        assertSays(result, "Pronto: a conta agora tem o papel de Administrador.", CONFIRMED)
    }

    @Test
    @Launch(value = ["grant-administrator", UNCONFIRMED], exitCode = 1)
    fun `refuses an account without the e-mail confirmed and ends with exit 1`(result: LaunchResult) {
        assertSays(result, "Recusado: a conta ainda não confirmou o e-mail.", UNCONFIRMED)
    }

    @Test
    @Launch(value = ["grant-administrator", MISSING], exitCode = 1)
    fun `refuses an e-mail without an account and ends with exit 1`(result: LaunchResult) {
        assertSays(result, "Recusado: nenhuma conta tem este e-mail.", MISSING)
    }

    @Test
    @Launch(value = ["grant-administrator"], exitCode = 2)
    fun `without the e-mail, shows how to use it and ends with exit 2`(result: LaunchResult) {
        assertTrue(result.output.contains("Uso: grant-administrator <e-mail>"), result.output)
    }

    /** A saída do processo traz também os logs da aplicação: nenhum dos dois mostra o e-mail. */
    private fun assertSays(result: LaunchResult, message: String, email: String) {
        assertTrue(result.output.contains(message), result.output)
        val everything = result.output + result.errorOutput
        assertFalse(everything.contains(email), everything)
    }
}
