package jandaira.events.adapters

import tools.jackson.databind.ObjectMapper
import io.nats.client.Connection
import io.nats.client.JetStreamApiException
import io.nats.client.PublishOptions
import io.nats.client.api.StorageType
import io.nats.client.api.StreamConfiguration
import jakarta.enterprise.context.ApplicationScoped
import jandaira.events.application.EVENT_STREAM
import jandaira.events.application.Event
import jandaira.events.application.EventPublisher
import jandaira.events.application.subjectOf
import jandaira.worker.OutageLog
import org.jboss.logging.Logger
import java.io.IOException
import java.time.Duration

private const val STREAM_NOT_FOUND = 10059

/** Um só stream, em disco, que guarda cada evento por 14 dias para poder reprocessar (AD-34). */
val STREAM_CONFIGURATION: StreamConfiguration = StreamConfiguration.builder()
    .name(EVENT_STREAM)
    .subjects(subjectOf(">"))
    .storageType(StorageType.File)
    .maxAge(Duration.ofDays(14))
    .build()

@ApplicationScoped
class JetStreamEvents(private val connection: Connection, private val objectMapper: ObjectMapper) : EventPublisher {
    private val outage = OutageLog(Logger.getLogger(JetStreamEvents::class.java), "NATS")

    @Volatile
    private var streamReady = false

    /** Cria o stream, ou o ajusta à configuração deste código. Devolve falso se o NATS não respondeu. */
    fun prepareStream(): Boolean {
        if (streamReady) return true
        return attempt {
            val management = connection.jetStreamManagement()
            if (streamExists()) management.updateStream(STREAM_CONFIGURATION) else management.addStream(STREAM_CONFIGURATION)
            streamReady = true
        }
    }

    // O id do evento vai em Nats-Msg-Id: se a mesma linha sair de novo, o JetStream descarta a cópia.
    // Se a publicação falha, a próxima rodada confere o stream de novo: ele pode ter sumido com o disco do NATS.
    override fun publish(event: Event): Boolean {
        val published = attempt {
            val options = PublishOptions.builder().messageId(event.id.toString()).expectedStream(EVENT_STREAM).build()
            connection.jetStream().publish(subjectOf(event.type), bodyOf(event), options)
        }
        if (!published) streamReady = false
        return published
    }

    /** Só o tipo, a conta do item e a conta que fez a mudança (AD-3). */
    private fun bodyOf(event: Event): ByteArray = objectMapper.writeValueAsBytes(
        mapOf("type" to event.type, "itemId" to event.itemId, "actorId" to event.actorId),
    )

    private fun streamExists(): Boolean =
        try {
            connection.jetStreamManagement().getStreamInfo(EVENT_STREAM)
            true
        } catch (error: JetStreamApiException) {
            if (error.apiErrorCode != STREAM_NOT_FOUND) throw error
            false
        }

    // A conexão também pode falhar ao nascer, com o NATS fora do ar; a próxima rodada tenta de novo.
    private fun attempt(action: () -> Unit): Boolean =
        try {
            action()
            outage.succeeded()
            true
        } catch (error: IOException) {
            failed(error)
        } catch (error: JetStreamApiException) {
            failed(error)
        } catch (error: RuntimeException) {
            failed(error)
        }

    private fun failed(error: Exception): Boolean {
        outage.failed(error)
        return false
    }
}
