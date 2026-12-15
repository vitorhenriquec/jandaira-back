package jandaira

import io.nats.client.Connection
import io.nats.client.JetStreamApiException
import io.nats.client.Message
import io.nats.client.Nats
import io.nats.client.Options
import io.nats.client.api.AckPolicy
import io.nats.client.api.ConsumerConfiguration
import io.nats.client.api.ConsumerInfo
import io.nats.client.api.DeliverPolicy
import io.nats.client.api.MessageInfo
import io.nats.client.api.StreamInfo
import io.nats.client.support.NatsJetStreamConstants.MSG_ID_HDR
import jandaira.events.application.EVENT_STREAM
import org.eclipse.microprofile.config.ConfigProvider
import org.testcontainers.DockerClientFactory
import java.time.Duration

private const val EMAIL_CONSUMER = "accounts-email"

/** O NATS dos testes, visto de fora do worker. */
class Queue : AutoCloseable {
    private val config = ConfigProvider.getConfig()
    private val connection: Connection = Nats.connect(
        Options.builder().server(config.getValue("jandaira.fila.url", String::class.java))
            .userInfo("worker", config.getValue("fila.senha", String::class.java)).build(),
    )
    private val management = connection.jetStreamManagement()

    fun stream(): StreamInfo = eventually("o worker criar o stream") { orNullIfMissing { management.getStreamInfo(EVENT_STREAM) } }

    fun emailConsumer(): ConsumerInfo =
        eventually("o worker criar o consumidor de e-mail") { orNullIfMissing { management.getConsumerInfo(EVENT_STREAM, EMAIL_CONSUMER) } }

    /** Espera o consumidor de e-mail tratar tudo o que já está no stream. */
    fun waitUntilEmailsAreHandled() {
        eventually("o consumidor de e-mail terminar") {
            emailConsumer().takeIf { it.numPending == 0L && it.numAckPending == 0L }
        }
    }

    /** A última mensagem guardada no assunto, ou nulo. */
    fun lastOn(subject: String): MessageInfo? = orNullIfMissing { management.getLastMessage(EVENT_STREAM, subject) }

    /** Entrega de novo, a quem o teste quiser, a mensagem [sequence] do stream, com o cabeçalho e o corpo de antes. */
    fun redeliver(sequence: Long): Message {
        val configuration = ConsumerConfiguration.builder().ackPolicy(AckPolicy.Explicit)
            .deliverPolicy(DeliverPolicy.ByStartSequence).startSequence(sequence).inactiveThreshold(Duration.ofMinutes(1))
            .build()
        val consumer = connection.getStreamContext(EVENT_STREAM).createOrUpdateConsumer(configuration)
        return checkNotNull(consumer.next(Duration.ofSeconds(5))) { "a mensagem $sequence não veio" }
    }

    fun pause() = docker().pauseContainerCmd(containerId()).exec()

    fun resume() = docker().unpauseContainerCmd(containerId()).exec()

    override fun close() = connection.close()

    private fun docker() = DockerClientFactory.instance().client()

    private fun containerId() = config.getValue(QUEUE_CONTAINER, String::class.java)

    private fun <T> orNullIfMissing(read: () -> T): T? =
        try {
            read()
        } catch (error: JetStreamApiException) {
            if (error.errorCode != 404) throw error
            null
        }
}

/** O id do evento, que o worker publica em Nats-Msg-Id. */
val MessageInfo.eventId: String? get() = headers?.getFirst(MSG_ID_HDR)
