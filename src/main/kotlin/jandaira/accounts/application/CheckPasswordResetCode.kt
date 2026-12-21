package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.PASSWORD_RESET_VALIDITY
import jandaira.accounts.domain.PasswordReset
import jandaira.accounts.domain.ResetCode
import jandaira.accounts.domain.ResetPermission
import jandaira.accounts.domain.normalizeEmail
import java.time.Clock

/** Como terminou a conferência de um código de troca de senha. */
sealed interface ResetCodeCheck {
    /** O código vale: a permissão de trocar a senha, por 15 minutos. Não é uma sessão. */
    class Granted(val permission: ResetPermission) : ResetCodeCheck

    /** Nenhum pedido do e-mail, com ou sem conta, tem este código. O erro contou, e ainda cabem [remainingAttempts]. */
    data class Wrong(val remainingAttempts: Int) : ResetCodeCheck

    /**
     * Não há o que tentar: o código venceu, já foi usado, foi trocado por um mais novo ou chegou a 5 erros, ou ninguém
     * pediu código para o e-mail.
     */
    data object Gone : ResetCodeCheck

    /** O texto não tem os 6 caracteres de um código. Não é uma tentativa e não conta como erro. */
    data object Malformed : ResetCodeCheck
}

@ApplicationScoped
class CheckPasswordResetCode(
    private val requests: PasswordResetRequests,
    private val codes: ResetCodes,
    private val permissions: ResetPermissions,
    private val clock: Clock,
) {
    /**
     * Confere e conta sob a trava do e-mail: códigos que chegam juntos não passam de 5 erros. A resposta a um código
     * errado depende só dos pedidos e dos erros do e-mail, nunca do envio, do prazo ou do uso, que revelariam se a
     * conta existe (AD-31).
     */
    @Transactional
    fun execute(emailText: String, codeText: String): ResetCodeCheck {
        val code = ResetCode.of(codeText)
        if (!code.isComplete) return ResetCodeCheck.Malformed
        val email = normalizeEmail(emailText)
        requests.lockUntilCommit(email)
        val latest = requests.findLatest(email) ?: return ResetCodeCheck.Gone
        val reset = requests.findByCode(email, codes.hash(email, code)) ?: return countFailure(email, latest)
        return grant(reset)
    }

    /** Conferir de novo um código que ainda vale dá outra permissão, no lugar da anterior. */
    private fun grant(reset: PasswordReset): ResetCodeCheck {
        val now = clock.instant()
        if (!reset.acceptsCode(now)) return ResetCodeCheck.Gone
        val permission = permissions.generate()
        requests.grantPermission(reset.id, permissions.hash(permission), now + PASSWORD_RESET_VALIDITY)
        return ResetCodeCheck.Granted(permission)
    }

    private fun countFailure(email: String, latest: PasswordReset): ResetCodeCheck {
        requests.countFailure(email, latest.id)
        // Lido sob a trava, antes da soma: falta descontar o erro de agora.
        val remaining = latest.remainingAttempts - 1
        return if (remaining > 0) ResetCodeCheck.Wrong(remaining) else ResetCodeCheck.Gone
    }
}
