package jandaira.accounts.domain

import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Por quanto tempo o código de troca de senha vale, contado do envio, e a permissão, contada do código certo (AD-31). */
val PASSWORD_RESET_VALIDITY: Duration = Duration.ofMinutes(15)

/** Quantos erros o código aceita: com o quinto, ele deixa de valer, mesmo que o certo venha depois (AD-31). */
const val MAXIMUM_CODE_FAILURES = 5

/** Quantos números o código tem. Quem o sorteia e quem o confere usam este mesmo valor. */
const val RESET_CODE_LENGTH = 6

/** Código de 6 números da mensagem "Código para trocar sua senha". O banco conhece só o HMAC dele. */
class ResetCode(val value: String) {
    /** Tem os 6 caracteres. Um código vazio, incompleto ou comprido não é uma tentativa. */
    val isComplete get() = value.length == RESET_CODE_LENGTH

    override fun toString() = "ResetCode(***)"

    companion object {
        private val SEPARATORS = Regex("""[\s\p{Z}\-]""")

        /** Como a pessoa escreve ou cola: espaço e traço entre os números não contam. */
        fun of(text: String) = ResetCode(text.replace(SEPARATORS, ""))
    }
}

/** HMAC do código, preso ao e-mail: o mesmo código de outro e-mail dá outro HMAC. */
class ResetCodeHash(val bytes: ByteArray) {
    override fun toString() = "ResetCodeHash(***)"
}

/** Permissão de trocar a senha, que vai num cookie próprio depois do código certo. Não é uma sessão. */
class ResetPermission(val value: String) {
    override fun toString() = "ResetPermission(***)"
}

class ResetPermissionHash(val bytes: ByteArray) {
    override fun toString() = "ResetPermissionHash(***)"
}

/**
 * Um pedido de código para um e-mail, com ou sem conta. Guarda os momentos de cada passo; as regras de prazo
 * ficam aqui, num lugar só.
 */
class PasswordReset(
    val id: UUID,
    /** Nulo quando o e-mail não tem conta: o pedido existe igual, mas nenhuma mensagem sai. */
    val accountId: AccountId?,
    val requestedAt: Instant,
    val sentAt: Instant? = null,
    val discardedAt: Instant? = null,
    val replacedAt: Instant? = null,
    val usedAt: Instant? = null,
    val permissionExpiresAt: Instant? = null,
    val failedAttempts: Int = 0,
    /** Quando saiu o aviso de que a senha foi trocada com este pedido. */
    val changeNoticeSentAt: Instant? = null,
) {
    /** Já saiu, foi descartado ou foi trocado por um mais novo: o worker não envia mais nada por ele. */
    val isSettled get() = sentAt != null || discardedAt != null || replacedAt != null

    /** A mensagem não saiu em 15 minutos desde o pedido: a pessoa pede outro. */
    fun isTooLateToSend(now: Instant) = !now.isBefore(requestedAt + PASSWORD_RESET_VALIDITY)

    /** Quantos erros ainda cabem antes de o código deixar de valer. */
    val remainingAttempts get() = MAXIMUM_CODE_FAILURES - failedAttempts

    /** O código vale: enviado, sem troca nem uso, com menos de 5 erros, e "agora" antes de 15 minutos desde o envio. */
    fun acceptsCode(now: Instant): Boolean {
        val sent = sentAt ?: return false
        return isOpen() && remainingAttempts > 0 && now.isBefore(sent + PASSWORD_RESET_VALIDITY)
    }

    /** A permissão dada pelo código certo ainda vale em [now]. Erros que vêm depois do código certo não a tiram. */
    fun permitsChange(now: Instant): Boolean {
        val deadline = permissionExpiresAt ?: return false
        return isOpen() && now.isBefore(deadline)
    }

    private fun isOpen() = discardedAt == null && replacedAt == null && usedAt == null

    override fun toString() = "PasswordReset($id)"
}
