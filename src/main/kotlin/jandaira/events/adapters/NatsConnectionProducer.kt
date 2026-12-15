package jandaira.events.adapters

import io.nats.client.Connection
import io.nats.client.Nats
import io.nats.client.Options
import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.inject.Disposes
import jakarta.enterprise.inject.Produces
import jakarta.inject.Singleton
import org.eclipse.microprofile.config.inject.ConfigProperty

private const val WORKER_USER = "worker"

// Depois de ligada, a conexão tenta voltar para sempre. Ela não depende do OpenBao nem do banco.
private const val RECONNECT_FOREVER = -1

/**
 * A conexão com o NATS, de quem publica e de quem consome. Ela só nasce no primeiro uso, que acontece apenas nas
 * tarefas do worker: a API nunca a abre. Se o NATS está fora do ar, o uso falha e a próxima tarefa tenta de novo.
 */
@Singleton
class NatsConnectionProducer(
    @ConfigProperty(name = "jandaira.fila.url") private val url: String,
    @ConfigProperty(name = "fila.senha") private val password: String,
) {
    @Produces
    @ApplicationScoped
    fun connection(): Connection = Nats.connect(
        Options.builder()
            .server(url)
            .userInfo(WORKER_USER, password)
            .connectionName("jandaira-worker")
            .maxReconnects(RECONNECT_FOREVER)
            .build(),
    )

    fun close(@Disposes connection: Connection) = connection.close()
}
