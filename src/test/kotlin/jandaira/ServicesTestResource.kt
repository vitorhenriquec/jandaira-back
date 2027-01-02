package jandaira

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.Transferable
import org.testcontainers.lifecycle.Startables
import org.testcontainers.utility.DockerImageName
import java.security.SecureRandom
import java.time.Duration
import java.util.HexFormat

private const val POSTGRES_PORT = 5432
private const val OPENBAO_PORT = 8200
private const val SMTP_PORT = 1025
private const val MAILPIT_PORT = 8025

/** Chave de configuração com o id do container do PostgreSQL. */
const val DATABASE_CONTAINER = "jandaira.teste.banco-container"

/** Chave de configuração com o endereço da API do Mailpit, onde os testes leem as mensagens enviadas. */
const val MAILBOX_ADDRESS = "jandaira.teste.caixa-de-email"

private val STARTUP_TIMEOUT = Duration.ofMinutes(3)

/**
 * Sobe os serviços de que a API precisa, com senhas sorteadas em cada execução.
 * As imagens são as mesmas versões de jandaira-infra; troque nos dois lugares.
 */
class ServicesTestResource : QuarkusTestResourceLifecycleManager {
    private val databasePassword = randomPassword()
    private val attemptsHmacKey = randomPassword()
    private val resetCodeHmacKey = randomPassword()
    private val openBaoRootToken = randomPassword()

    private val postgres = container("postgres:18.7-alpine", POSTGRES_PORT)
        .withEnv("POSTGRES_DB", "jandaira")
        .withEnv("POSTGRES_PASSWORD", randomPassword())
        .withCopyToContainer(Transferable.of(applicationUserSql()), "/docker-entrypoint-initdb.d/10-application.sql")
        // A mensagem sai duas vezes: o banco reinicia depois de criar o usuário.
        .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 2))

    private val openBao = container("openbao/openbao:2.7.3", OPENBAO_PORT)
        .withCommand("server", "-dev")
        .withEnv("BAO_DEV_ROOT_TOKEN_ID", openBaoRootToken)
        .withEnv("BAO_DEV_LISTEN_ADDRESS", "0.0.0.0:$OPENBAO_PORT")
        .withEnv("BAO_ADDR", "http://127.0.0.1:$OPENBAO_PORT")
        .withEnv("BAO_TOKEN", openBaoRootToken)
        .waitingFor(Wait.forHttp("/v1/sys/health"))

    // O modo de falhas deixa os testes fazerem o SMTP recusar mensagens, como um servidor fora do ar.
    private val mailpit = container("axllent/mailpit:v1.35.1", SMTP_PORT)
        .withExposedPorts(SMTP_PORT, MAILPIT_PORT)
        .withEnv("MP_ENABLE_CHAOS", "true")
        .withEnv("MP_DISABLE_VERSION_CHECK", "true")
        .waitingFor(Wait.forHttp("/readyz").forPort(MAILPIT_PORT))

    private val services = listOf(postgres, openBao, mailpit)

    override fun start(): Map<String, String> {
        services.forEach { it.withStartupTimeout(STARTUP_TIMEOUT) }
        Startables.deepStart(services).join()
        storePasswordsInOpenBao()
        return serviceAddresses() + backendAccess()
    }

    override fun stop() = services.forEach { it.stop() }

    private fun serviceAddresses() = mapOf(
        "JANDAIRA_BANCO_URL" to "jdbc:postgresql://${postgres.address(POSTGRES_PORT)}/jandaira",
        "JANDAIRA_OPENBAO_URL" to "http://${openBao.address(OPENBAO_PORT)}",
        // Os testes fazem o papel do Caddy: saem deste endereço e escrevem X-Forwarded-For.
        "JANDAIRA_PROXY" to "127.0.0.1",
        "JANDAIRA_EMAIL_SERVIDOR" to mailpit.host,
        "JANDAIRA_EMAIL_PORTA" to mailpit.getMappedPort(SMTP_PORT).toString(),
        // Para os testes lerem o log do PostgreSQL, que também não pode trazer dados de ninguém.
        DATABASE_CONTAINER to postgres.containerId,
        MAILBOX_ADDRESS to "http://${mailpit.address(MAILPIT_PORT)}",
    )

    private fun storePasswordsInOpenBao() {
        bao("secrets", "enable", "-path=jandaira", "kv-v2")
        bao(
            "kv", "put", "jandaira/backend",
            "banco.senha=$databasePassword",
            "contas.chave-hmac=$attemptsHmacKey",
            "contas.chave-hmac-codigo=$resetCodeHmacKey",
        )
    }

    /** Cria o mesmo acesso de jandaira-infra: AppRole que só lê os segredos do backend. */
    private fun backendAccess(): Map<String, String> {
        val policyFile = "/tmp/backend.hcl"
        val policy = """path "jandaira/data/backend" { capabilities = ["read"] }"""
        openBao.copyFileToContainer(Transferable.of(policy), policyFile)
        bao("policy", "write", "backend", policyFile)
        bao("auth", "enable", "approle")
        bao("write", "auth/approle/role/backend", "token_policies=backend", "token_ttl=1h")
        return mapOf(
            "JANDAIRA_OPENBAO_PAPEL" to bao("read", "-field=role_id", "auth/approle/role/backend/role-id"),
            "JANDAIRA_OPENBAO_CHAVE" to bao("write", "-f", "-field=secret_id", "auth/approle/role/backend/secret-id"),
        )
    }

    private fun bao(vararg arguments: String): String {
        val result = openBao.execInContainer("bao", *arguments)
        // Só os dois primeiros argumentos: os outros podem trazer senha.
        check(result.exitCode == 0) { "O OpenBao recusou \"${arguments.take(2)}\": ${result.stderr}" }
        return result.stdout.trim()
    }

    /** A aplicação usa um usuário próprio, sem poderes de administrador, como em jandaira-infra. */
    private fun applicationUserSql() = """
        CREATE ROLE jandaira_app LOGIN PASSWORD '$databasePassword';
        REVOKE ALL ON DATABASE jandaira FROM PUBLIC;
        GRANT CONNECT, CREATE, TEMPORARY ON DATABASE jandaira TO jandaira_app;
        REVOKE ALL ON SCHEMA public FROM PUBLIC;
    """.trimIndent()
}

private fun container(image: String, port: Int): GenericContainer<*> =
    GenericContainer(DockerImageName.parse(image)).withExposedPorts(port)

private fun GenericContainer<*>.address(port: Int) = "$host:${getMappedPort(port)}"

private fun randomPassword(): String =
    HexFormat.of().formatHex(ByteArray(24).also { SecureRandom().nextBytes(it) })
