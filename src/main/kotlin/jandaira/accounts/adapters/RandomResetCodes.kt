package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.ResetCodes
import jandaira.accounts.domain.ResetCode
import jandaira.accounts.domain.ResetCodeHash

@ApplicationScoped
class RandomResetCodes(private val hmac: ResetCodeHmac) : ResetCodes {
    override fun generate() = ResetCode(RandomCodes.sixDigits())

    override fun hash(email: String, code: ResetCode) = ResetCodeHash(hmac.of(email, code))
}
