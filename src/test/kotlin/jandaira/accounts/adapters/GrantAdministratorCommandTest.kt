package jandaira.accounts.adapters

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import jandaira.DATABASE_CONTAINER
import jandaira.ServicesTestResource
import jandaira.accounts.AccountsDatabase
import jandaira.accounts.createAccount
import jandaira.accounts.createConfirmedAccount
import jandaira.accounts.newEmail
import jandaira.logWhile
import org.eclipse.microprofile.config.ConfigProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.testcontainers.DockerClientFactory
import org.testcontainers.utility.LogUtils
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.util.logging.Logger

/** O que o comando escreve e com que código termina. Nunca o e-mail, nem na saída, nem nos logs. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class GrantAdministratorCommandTest {
    @Inject
    lateinit var command: GrantAdministratorCommand

    @Inject
    lateinit var accounts: AccountsDatabase

    @Test
    fun `gives the role, then says the account already has it, both with exit 0`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)

        assertEquals(Ran(0, "Pronto: a conta agora tem o papel de Administrador."), run("grant-administrator", email))
        assertEquals(Ran(0, "Nada mudou: a conta já tem o papel de Administrador."), run("grant-administrator", email))
        assertEquals("ADMINISTRATOR", accounts.roleOf(email))
    }

    @Test
    fun `refuses an account without the e-mail confirmed, with exit 1`() {
        val email = newEmail()
        createAccount(email = email).then().statusCode(201)

        assertEquals(
            Ran(1, "Recusado: a conta ainda não confirmou o e-mail. Nenhum papel mudou."),
            run("grant-administrator", email),
        )
    }

    @Test
    fun `refuses an e-mail without an account, or out of the format, with exit 1`() {
        listOf(newEmail(), "ana@exemplo").forEach {
            assertEquals(
                Ran(1, "Recusado: nenhuma conta tem este e-mail. Confira o endereço. Nenhum papel mudou."),
                run("grant-administrator", it),
            )
        }
    }

    @Test
    fun `without the e-mail, or with something else, shows how to use it and changes nothing`() {
        val email = newEmail()
        createConfirmedAccount(accounts, email)

        listOf(listOf("grant-administrator"), listOf("grant-administrator", email, "extra"), listOf("outro", email))
            .forEach { arguments ->
                val ran = run(*arguments.toTypedArray())
                assertEquals(2, ran.exitCode, arguments.toString())
                assertTrue(ran.output.startsWith("Uso: grant-administrator <e-mail>"), ran.output)
            }
        assertEquals(null, accounts.roleOf(email))
    }

    @Test
    fun `neither the output nor the logs show the e-mail, and nothing asks for a password`() {
        val emails = listOf(newEmail(), newEmail(), newEmail())
        createConfirmedAccount(accounts, emails[0])
        createAccount(email = emails[1]).then().statusCode(201)
        val outputs = mutableListOf<String>()

        val log = logWhile {
            emails.forEach { outputs += run("grant-administrator", it).output }
            outputs += run("grant-administrator", emails[0]).output
            outputs += run("grant-administrator", emails[0], "extra").output
            Logger.getLogger("jandaira.test").info("fim do teste")
        }

        assertTrue(log.contains("fim do teste"), "o teste não estava lendo o log")
        val everything = outputs.joinToString("\n") + log + databaseLog()
        emails.forEach { assertFalse(everything.contains(it), everything) }
        assertFalse(outputs.joinToString().lowercase().contains("senha"), outputs.toString())
    }

    private fun run(vararg arguments: String): Ran {
        val output = ByteArrayOutputStream()
        val exitCode = PrintStream(output, true, Charsets.UTF_8).use { command.run(arguments.toList(), it) }
        return Ran(exitCode, output.toString(Charsets.UTF_8).trim())
    }

    private fun databaseLog(): String = LogUtils.getOutput(
        DockerClientFactory.instance().client(),
        ConfigProvider.getConfig().getValue(DATABASE_CONTAINER, String::class.java),
    )

    private data class Ran(val exitCode: Int, val output: String)
}
