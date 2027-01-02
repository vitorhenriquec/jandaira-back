package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.ResetCode

interface PasswordResetMailer {
    /** Volta só depois de o servidor de e-mail aceitar a mensagem. Se ele recusar ou não responder, lança o erro. */
    fun send(recipient: AccountContact, code: ResetCode)
}
