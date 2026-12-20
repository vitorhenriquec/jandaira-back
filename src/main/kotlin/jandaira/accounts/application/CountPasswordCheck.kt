package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.ClientNetwork
import java.time.Clock
import java.time.Duration

/** Como terminou a conferência de uma senha, ao entrar ou com a conta já aberta. */
sealed interface PasswordCheck {
    data object Right : PasswordCheck

    data object Wrong : PasswordCheck

    /** Houve erros demais. Não diz se a senha desta tentativa estava certa. */
    class MustWait(val remaining: Duration) : PasswordCheck
}

/** Um limite só para toda senha conferida (AD-27): os erros de "Entrar" e os da conta aberta se somam. */
@ApplicationScoped
class CountPasswordCheck(
    private val readSignInWait: ReadSignInWait,
    private val failedSignIns: FailedSignIns,
    private val clock: Clock,
) {
    /**
     * Conta o erro, ou zera os do e-mail no acerto. Confere a espera de novo, sob trava, porque o limite pode ter
     * chegado durante o cálculo da senha: nesse caso, a resposta não diz se ela estava certa.
     */
    @Transactional
    fun execute(email: String, network: ClientNetwork, matches: Boolean): PasswordCheck {
        failedSignIns.lockUntilCommit(email, network)
        readSignInWait.execute(email, network)?.let { return PasswordCheck.MustWait(it) }
        if (matches) {
            failedSignIns.forget(email)
            return PasswordCheck.Right
        }
        failedSignIns.add(email, network, clock.instant())
        return PasswordCheck.Wrong
    }
}
