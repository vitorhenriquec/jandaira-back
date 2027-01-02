package jandaira.accounts.application

import jandaira.accounts.domain.AccountRole
import java.time.Duration

/** Como terminou a leitura de uma conta, ou a troca do papel dela, pela tela "Mudar papel". */
sealed interface AccountRoleResult {
    /** A conta como está agora, depois da troca, se houve uma. */
    class Found(val account: AccountRole) : AccountRoleResult

    data object NoSession : AccountRoleResult

    /** A conta de quem pede não tem o papel de Administrador: para ela, a tela não existe (AD-16). */
    data object NotAdministrator : AccountRoleResult

    data object AccountNotFound : AccountRoleResult

    /** Falta um campo, ou algum valor não é um dos previstos. Só na troca, como os abaixo. */
    data object UnknownValue : AccountRoleResult

    /** O papel mudou depois de quem pede ler a conta. */
    data object AlreadyChanged : AccountRoleResult

    data object EmailNotConfirmed : AccountRoleResult

    /** A mudança envolve o papel de Administrador, e a senha de quem pede não veio. Não conta como erro. */
    data object PasswordMissing : AccountRoleResult

    data object PasswordWrong : AccountRoleResult

    /** Houve erros demais, somados aos de "Entrar". Não diz se a senha desta tentativa estava certa. */
    class MustWait(val remaining: Duration) : AccountRoleResult

    /** A mudança deixaria a Jandaira sem administrador. */
    data object LastAdministrator : AccountRoleResult
}
