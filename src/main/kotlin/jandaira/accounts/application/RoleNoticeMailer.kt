package jandaira.accounts.application

import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.Role

interface RoleNoticeMailer {
    /**
     * Avisa que a conta agora tem o papel [role]. Volta só depois de o servidor de e-mail aceitar a mensagem. Se
     * ele recusar ou não responder, lança o erro.
     */
    fun sendRoleGranted(recipient: AccountContact, role: Role)
}
