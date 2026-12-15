package jandaira.accounts.adapters

import tools.jackson.databind.ObjectMapper
import io.nats.client.Connection
import io.nats.client.Message
import io.nats.client.MessageConsumer
import io.nats.client.api.AckPolicy
import io.nats.client.api.ConsumerConfiguration
import io.nats.client.api.DeliverPolicy
import io.nats.client.support.NatsJetStreamConstants.MSG_ID_HDR
import io.quarkus.scheduler.Scheduled
import jakarta.annotation.PreDestroy
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.SendConfirmationEmail
import jandaira.accounts.domain.AccountId
import jandaira.events.application.EVENT_STREAM
import jandaira.events.application.retryDelayAfter
import jandaira.events.application.subjectOf
import jandaira.worker.OutageLog
import jandaira.worker.WorkerMode
import org.jboss.logging.Logger
import java.time.Duration
import java.util.UUID

private const val CONSUMER_NAME = "accounts-email"
private const val NO_LIMIT = -1L

/**
 * Consumidor durável de `accounts`, só para os pedidos da mensagem de confirmação (AD-34). Lê desde o começo do
 * stream, sem esperar, e só confirma depois do envio. O tempo de confirmação passa do limite do envio por SMTP.
 */
val EMAIL_CONSUMER_CONFIGURATION: ConsumerConfiguration = ConsumerConfiguration.builder()
    .durable(CONSUMER_NAME)
    .filterSubject(subjectOf(CONFIRMATION_REQUESTED))
    .ackPolicy(AckPolicy.Explicit)
    .deliverPolicy(DeliverPolicy.All)
    .maxDeliver(NO_LIMIT)
    .ackWait(Duration.ofMinutes(2))
    .build()

@ApplicationScoped
class NatsConfirmationEmailConsumer(
    private val connection: Connection,
    private val sendConfirmationEmail: SendConfirmationEmail,
    private val objectMapper: ObjectMapper,
) {
    private val log = Logger.getLogger(NatsConfirmationEmailConsumer::class.java)
    private val outage = OutageLog(log, "NATS, para o consumidor de e-mail,")

    @Volatile
    private var running: MessageConsumer? = null

    /** No worker, cria o consumidor e passa a receber. Se o NATS ou o stream ainda não existem, tenta de novo. */
    @Scheduled(
        every = "1s",
        concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
        skipExecutionIf = WorkerMode.Disabled::class,
    )
    fun keepReceiving() {
        if (running?.isFinished == false) return
        try {
            val consumer = connection.getStreamContext(EVENT_STREAM).createOrUpdateConsumer(EMAIL_CONSUMER_CONFIGURATION)
            running = consumer.consume(::receive)
            outage.succeeded()
        } catch (error: Exception) {
            outage.failed(error)
        }
    }

    /** Envia e confirma; se falha, devolve a mensagem para outra tentativa, com espera crescente, sem desistir. */
    fun receive(message: Message) {
        val request = requestOf(message) ?: return discard(message, "sem Nats-Msg-Id")
        val account = accountOf(message) ?: return discard(message, "sem itemId válido")
        try {
            sendConfirmationEmail.execute(request, account)
            message.ack()
        } catch (error: Exception) {
            val delay = retryDelayAfter(message.metaData().deliveredCount())
            // Só o tipo do erro: a mensagem de um servidor de e-mail pode trazer o endereço.
            log.warnf("A mensagem de confirmação não saiu (%s); nova tentativa em %d s", error.javaClass.name, delay.seconds)
            message.nakWithDelay(delay)
        }
    }

    @PreDestroy
    fun stop() {
        running?.stop()
    }

    // O id do pedido é o do evento na outbox, que o worker publica em Nats-Msg-Id.
    private fun requestOf(message: Message): UUID? =
        message.headers?.getFirst(MSG_ID_HDR)?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    private fun accountOf(message: Message): AccountId? =
        runCatching { AccountId(UUID.fromString(objectMapper.readTree(message.data).path("itemId").asString())) }
            .getOrNull()

    /** Sem o pedido ou a conta, nenhuma tentativa daria certo: a mensagem sai da fila, e o log avisa, sem o conteúdo. */
    private fun discard(message: Message, reason: String) {
        log.errorf("Mensagem %s em %s descartada", reason, message.subject)
        message.term()
    }
}
