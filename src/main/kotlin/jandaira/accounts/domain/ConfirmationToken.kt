package jandaira.accounts.domain

import java.time.Duration

/** Por quanto tempo o link de confirmação vale, contado do envio da mensagem (AD-31). */
val CONFIRMATION_LINK_VALIDITY: Duration = Duration.ofDays(7)

/**
 * Código do link que confirma o e-mail. Vai depois do `#`, para não chegar ao log de nenhum servidor;
 * o banco conhece apenas o resumo.
 */
class ConfirmationToken(val value: String) {
    override fun toString() = "ConfirmationToken(***)"
}

class ConfirmationTokenHash(val bytes: ByteArray) {
    override fun toString() = "ConfirmationTokenHash(***)"
}
