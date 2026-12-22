package jandaira.accounts.application

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.ClientNetwork
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import java.time.Clock
import java.time.Duration

/** Como terminou a conferência de uma senha, ao entrar ou com a conta já aberta. */
sealed interface PasswordCheck {
    data object Right : PasswordCheck

    /** Também a senha certa que já não vale: ninguém é avisado da diferença (E01-REQ-06). */
    data object Wrong : PasswordCheck

    /** Houve erros demais. Não diz se a senha desta tentativa estava certa. */
    class MustWait(val remaining: Duration) : PasswordCheck
}

/** Um limite só para toda senha conferida (AD-27): os erros de "Entrar" e os da conta aberta se somam. */
@ApplicationScoped
class CountPasswordCheck(
    private val readSignInWait: ReadSignInWait,
    private val failedSignIns: FailedSignIns,
    private val accounts: Accounts,
    private val clock: Clock,
) {
    /**
     * Conta o erro, ou zera os do e-mail no acerto. Confere a espera de novo, sob trava, porque o limite pode ter
     * chegado durante o cálculo da senha: nesse caso, a resposta não diz se ela estava certa.
     * Recebe em [verified] o resumo com que a senha conferiu, ou nulo se ela não conferiu.
     */
    @Transactional
    fun execute(email: String, network: ClientNetwork, verified: PasswordHash?): PasswordCheck {
        failedSignIns.lockUntilCommit(email, network)
        readSignInWait.execute(email, network)?.let { return PasswordCheck.MustWait(it) }
        // O e-mail que a regra recusa não tem conta, e o banco nem aceitaria alguns caracteres dele.
        val accountEmail = (Email.check(email) as? Accepted)?.value
        if (accountEmail != null && verified != null && accounts.acceptPassword(accountEmail, verified)) {
            failedSignIns.forget(email)
            return PasswordCheck.Right
        }
        failedSignIns.add(email, network, clock.instant())
        accountEmail?.let(accounts::countWrongPassword)
        return PasswordCheck.Wrong
    }
}
