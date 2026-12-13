package jandaira.accounts.application

import jandaira.accounts.domain.Password
import jandaira.accounts.domain.PasswordHash

interface PasswordHasher {
    fun hash(password: Password): PasswordHash
}
