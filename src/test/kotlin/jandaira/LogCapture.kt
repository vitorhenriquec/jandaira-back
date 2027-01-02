package jandaira

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.logging.Handler
import java.util.logging.LogManager
import java.util.logging.LogRecord

/** Tudo o que a aplicação escreveu no log enquanto [action] rodava, uma linha por registro, com os parâmetros. */
fun logWhile(action: () -> Unit): String {
    val lines = ConcurrentLinkedQueue<String>()
    val handler = object : Handler() {
        override fun publish(record: LogRecord) {
            // As mensagens do JBoss Logging vêm no formato do printf, como "nova tentativa em %d s".
            val message = record.parameters?.let { runCatching { record.message.format(*it) }.getOrNull() } ?: record.message
            lines += "$message ${record.parameters?.toList()} ${record.thrown?.stackTraceToString()}"
        }
        override fun flush() = Unit
        override fun close() = Unit
    }
    val root = LogManager.getLogManager().getLogger("")
    root.addHandler(handler)
    try {
        action()
    } finally {
        root.removeHandler(handler)
    }
    return lines.joinToString("\n")
}
