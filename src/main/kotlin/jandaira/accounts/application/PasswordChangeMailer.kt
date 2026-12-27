package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact
import java.time.Instant

interface PasswordChangeMailer {
    /**
     * Avisa que a senha da conta foi trocada em [changedAt]. Volta só depois de o servidor de e-mail aceitar a
     * mensagem. Se ele recusar ou não responder, lança o erro.
     */
    fun sendPasswordChanged(recipient: AccountContact, changedAt: Instant)
}
