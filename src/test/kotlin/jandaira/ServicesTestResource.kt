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
private const val RUSTFS_PORT = 9000
private const val OPENSEARCH_PORT = 9200
private const val NATS_PORT = 4222
private const val NATS_MONITORING_PORT = 8222
private const val SMTP_PORT = 1025
private const val MAILPIT_PORT = 8025

/** Chave de configuração com o id do container do PostgreSQL. */
const val DATABASE_CONTAINER = "jandaira.teste.banco-container"

/** Chave de configuração com o id do container do NATS, para os testes o pausarem. */
const val QUEUE_CONTAINER = "jandaira.teste.fila-container"

/** Chave de configuração com o endereço do monitoramento do NATS, que lista as conexões abertas. */
const val QUEUE_MONITORING_ADDRESS = "jandaira.teste.fila-monitoramento"

/** Chave de configuração com o endereço da API do Mailpit, onde os testes leem as mensagens enviadas. */
const val MAILBOX_ADDRESS = "jandaira.teste.caixa-de-email"

private val STARTUP_TIMEOUT = Duration.ofMinutes(3)

/**
 * Sobe os serviços de que a API precisa, com senhas sorteadas em cada execução.
 * As imagens são as mesmas versões de jandaira-infra; troque nos dois lugares.
 */
class ServicesTestResource : QuarkusTestResourceLifecycleManager {
    private val databasePassword = randomPassword()
    private val storageAccessKey = randomPassword()
    private val storageSecretKey = randomPassword()
    // O OpenSearch exige maiúscula, minúscula, número e símbolo.
    private val searchPassword = "Jd-${randomPassword()}-Xk7"
    private val attemptsHmacKey = randomPassword()
    private val queuePassword = randomPassword()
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

    private val rustFs = container("rustfs/rustfs:1.0.7", RUSTFS_PORT)
        .withEnv("RUSTFS_VOLUMES", "/data")
        .withEnv("RUSTFS_ADDRESS", "0.0.0.0:$RUSTFS_PORT")
        .withEnv("RUSTFS_CONSOLE_ENABLE", "false")
        .withEnv("RUSTFS_ACCESS_KEY", storageAccessKey)
        .withEnv("RUSTFS_SECRET_KEY", storageSecretKey)
        .waitingFor(Wait.forHttp("/health"))

    private val openSearch = container("opensearchproject/opensearch:3.10.1", OPENSEARCH_PORT)
        .withEnv("discovery.type", "single-node")
        .withEnv("OPENSEARCH_INITIAL_ADMIN_PASSWORD", searchPassword)
        .withEnv("OPENSEARCH_JAVA_OPTS", "-Xms768m -Xmx768m")
        .withEnv("DISABLE_PERFORMANCE_ANALYZER_AGENT_CLI", "true")
        .waitingFor(
            Wait.forHttps("/_cluster/health?wait_for_status=yellow&timeout=3s")
                .allowInsecure()
                .withBasicCredentials("admin", searchPassword),
        )

    private val nats = container("nats:2.15.3-alpine", NATS_PORT)
        .withExposedPorts(NATS_PORT, NATS_MONITORING_PORT)
        .withCommand("-js", "-sd", "/data", "-m", "$NATS_MONITORING_PORT", "--user", "worker", "--pass", queuePassword)
        .waitingFor(Wait.forHttp("/healthz?js-enabled-only=true").forPort(NATS_MONITORING_PORT))

    // O modo de falhas deixa os testes fazerem o SMTP recusar mensagens, como um servidor fora do ar.
    private val mailpit = container("axllent/mailpit:v1.35.1", SMTP_PORT)
        .withExposedPorts(SMTP_PORT, MAILPIT_PORT)
        .withEnv("MP_ENABLE_CHAOS", "true")
        .withEnv("MP_DISABLE_VERSION_CHECK", "true")
        .waitingFor(Wait.forHttp("/readyz").forPort(MAILPIT_PORT))

    private val services = listOf(postgres, openBao, rustFs, openSearch, nats, mailpit)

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
        "JANDAIRA_ARQUIVOS_URL" to "http://${rustFs.address(RUSTFS_PORT)}",
        "JANDAIRA_BUSCA_ENDERECO" to openSearch.address(OPENSEARCH_PORT),
        "JANDAIRA_BUSCA_ACEITAR_QUALQUER_CERTIFICADO" to "true",
        // Os testes fazem o papel do Caddy: saem deste endereço e escrevem X-Forwarded-For.
        "JANDAIRA_PROXY" to "127.0.0.1",
        "JANDAIRA_FILA_URL" to "nats://${nats.address(NATS_PORT)}",
        "JANDAIRA_EMAIL_SERVIDOR" to mailpit.host,
        "JANDAIRA_EMAIL_PORTA" to mailpit.getMappedPort(SMTP_PORT).toString(),
        // Nos testes, a mesma aplicação é API e worker: o cadastro manda a mensagem até o Mailpit.
        "JANDAIRA_WORKER" to "true",
        // Para os testes lerem o log do PostgreSQL, que também não pode trazer dados de ninguém.
        DATABASE_CONTAINER to postgres.containerId,
        QUEUE_CONTAINER to nats.containerId,
        QUEUE_MONITORING_ADDRESS to "http://${nats.address(NATS_MONITORING_PORT)}",
        MAILBOX_ADDRESS to "http://${mailpit.address(MAILPIT_PORT)}",
    )

    private fun storePasswordsInOpenBao() {
        bao("secrets", "enable", "-path=jandaira", "kv-v2")
        bao(
            "kv", "put", "jandaira/backend",
            "banco.senha=$databasePassword",
            "arquivos.acesso=$storageAccessKey",
            "arquivos.segredo=$storageSecretKey",
            "busca.senha=$searchPassword",
            "contas.chave-hmac=$attemptsHmacKey",
            "fila.senha=$queuePassword",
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
