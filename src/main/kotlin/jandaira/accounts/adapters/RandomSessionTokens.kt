package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.SessionTokens
import jandaira.accounts.domain.SessionToken
import jandaira.accounts.domain.SessionTokenHash
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private const val TOKEN_BYTES = 32

@ApplicationScoped
class RandomSessionTokens : SessionTokens {
    private val random = SecureRandom()

    override fun generate(): SessionToken {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        return SessionToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))
    }

    // SHA-256 basta: o código é aleatório e longo, então ninguém o descobre por tentativas, como faria com uma senha.
    override fun hash(token: SessionToken) =
        SessionTokenHash(MessageDigest.getInstance("SHA-256").digest(token.value.toByteArray()))
}
