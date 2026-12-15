package jandaira.accounts.application

import jandaira.accounts.ManualClock
import jandaira.accounts.domain.Accepted
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.ConfirmationToken
import jandaira.accounts.domain.Email
import jandaira.accounts.domain.PasswordHash
import jandaira.accounts.domain.PersonName
import java.io.IOException

/** Ana, com a conta criada e os links que a mensagem de confirmação levou. */
class EmailConfirmationFixture {
    val accounts = InMemoryAccounts()
    val confirmations = InMemoryEmailConfirmations()
    val tokens = NumberedConfirmationTokens()
    val clock = ManualClock()
    private val mailer = RecordingConfirmationMailer()
    private val sendConfirmationEmail = SendConfirmationEmail(accounts, confirmations, tokens, mailer, clock)
    private var lastRequest = 0L

    val ana: AccountId = add("Ana Souza", "ana@exemplo.com")

    /** Envia uma mensagem nova, com um link que toma o lugar do anterior, e devolve o código dele. */
    fun sendLink(): ConfirmationToken {
        sendConfirmationEmail.execute(requestAt(++lastRequest), ana)
        return tokens.last
    }

    /** O link é gravado, mas o servidor de e-mail recusa a mensagem: ele nunca é enviado. */
    fun prepareLinkThatIsNeverSent(): ConfirmationToken {
        mailer.beforeSending = { throw IOException("servidor de e-mail fora do ar") }
        runCatching { sendConfirmationEmail.execute(requestAt(++lastRequest), ana) }
        mailer.beforeSending = {}
        return tokens.last
    }

    private fun add(name: String, email: String): AccountId {
        val personName = (PersonName.check(name) as Accepted).value
        val address = (Email.check(email) as Accepted).value
        return checkNotNull(accounts.add(personName, address, PasswordHash("x")))
    }
}
