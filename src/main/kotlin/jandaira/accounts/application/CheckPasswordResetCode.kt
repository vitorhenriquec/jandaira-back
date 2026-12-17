package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.PASSWORD_RESET_VALIDITY
import jandaira.accounts.domain.ResetCode
import jandaira.accounts.domain.ResetPermission
import jandaira.accounts.domain.normalizeEmail
import java.time.Clock

/** Como terminou a conferência de um código de troca de senha. */
sealed interface ResetCodeCheck {
    /** O código vale: a permissão de trocar a senha, por 15 minutos. Não é uma sessão. */
    class Granted(val permission: ResetPermission) : ResetCodeCheck

    /** Nenhum pedido do e-mail tem este código. Também é a resposta para o e-mail sem conta. */
    data object Wrong : ResetCodeCheck

    /** O código é de um pedido do e-mail, mas venceu, já foi usado ou foi trocado por um mais novo. */
    data object Gone : ResetCodeCheck
}

@ApplicationScoped
class CheckPasswordResetCode(
    private val requests: PasswordResetRequests,
    private val codes: ResetCodes,
    private val permissions: ResetPermissions,
    private val clock: Clock,
) {
    /** Conferir de novo um código que ainda vale dá outra permissão, no lugar da anterior. */
    @Transactional
    fun execute(emailText: String, codeText: String): ResetCodeCheck {
        val email = normalizeEmail(emailText)
        val reset = requests.findByCode(email, codes.hash(email, ResetCode.of(codeText))) ?: return ResetCodeCheck.Wrong
        val now = clock.instant()
        if (!reset.acceptsCode(now)) return ResetCodeCheck.Gone
        val permission = permissions.generate()
        requests.grantPermission(reset.id, permissions.hash(permission), now + PASSWORD_RESET_VALIDITY)
        return ResetCodeCheck.Granted(permission)
    }
}
