package jandaira.accounts.adapters

import io.quarkus.mailer.Mail
import io.quarkus.mailer.Mailer
import io.quarkus.qute.Location
import io.quarkus.qute.Template
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.PasswordResetMailer
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.PASSWORD_RESET_VALIDITY
import jandaira.accounts.domain.ResetCode

/** Sem o código: o assunto aparece na tela bloqueada do celular (AD-31). */
const val PASSWORD_RESET_SUBJECT = "Código para trocar sua senha"

/** A mensagem em HTML e em texto puro, com o código numa linha própria, como "482 913". */
@ApplicationScoped
class QutePasswordResetMailer(
    private val mailer: Mailer,
    @Location("emails/password-reset-code.html") private val html: Template,
    @Location("emails/password-reset-code.txt") private val text: Template,
) : PasswordResetMailer {
    override fun send(recipient: AccountContact, code: ResetCode) {
        val shown = code.value.chunked(3).joinToString(" ")
        val mail = Mail.withHtml(recipient.email, PASSWORD_RESET_SUBJECT, render(html, shown)).setText(render(text, shown))
        mailer.send(mail)
    }

    private fun render(template: Template, code: String) =
        template.data("code", code).data("minutes", PASSWORD_RESET_VALIDITY.toMinutes()).render()
}
