package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.ConfirmationToken

interface ConfirmationMailer {
    /** Volta só depois de o servidor de e-mail aceitar a mensagem. Se ele recusar ou não responder, lança o erro. */
    fun send(recipient: AccountContact, token: ConfirmationToken)
}
