package jandaira.accounts.application

import java.time.Duration

/** Como terminou uma tentativa de entrar. */
sealed interface SignInResult {
    class Opened(val openedSession: OpenedSession) : SignInResult

    /** O e-mail ou a senha não confere, sem dizer qual dos dois. */
    data object Refused : SignInResult

    /** Houve erros demais. Não diz se a senha desta tentativa estava certa. */
    class MustWait(val remaining: Duration) : SignInResult
}
