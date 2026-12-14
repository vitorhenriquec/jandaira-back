package jandaira.accounts.application

import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordAttempt
import jandaira.accounts.domain.PasswordHash

interface PasswordHasher {
    /** Resumo que não é de ninguém. Conferir uma senha com ele custa o mesmo que com o de uma conta. */
    val decoyHash: PasswordHash

    fun hash(password: Password): PasswordHash

    fun matches(attempt: PasswordAttempt, hash: PasswordHash): Boolean
}
