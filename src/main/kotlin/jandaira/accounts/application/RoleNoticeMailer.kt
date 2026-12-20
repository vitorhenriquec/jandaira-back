package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact

interface RoleNoticeMailer {
    /**
     * Avisa que a conta agora tem o papel de Revisor. Volta só depois de o servidor de e-mail aceitar a mensagem. Se
     * ele recusar ou não responder, lança o erro.
     */
    fun sendReviewerGranted(recipient: AccountContact)
}
