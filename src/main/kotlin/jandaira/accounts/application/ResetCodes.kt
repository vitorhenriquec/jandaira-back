package jandaira.accounts.application

import jandaira.accounts.domain.ResetCode
import jandaira.accounts.domain.ResetCodeHash

interface ResetCodes {
    /** 6 números, de um gerador criptográfico. */
    fun generate(): ResetCode

    /** HMAC do código preso ao e-mail, que chega já normalizado. */
    fun hash(email: String, code: ResetCode): ResetCodeHash
}
