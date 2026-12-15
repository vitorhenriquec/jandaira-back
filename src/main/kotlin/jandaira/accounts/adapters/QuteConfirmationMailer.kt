package jandaira.accounts.adapters

import io.quarkus.mailer.Mail
import io.quarkus.mailer.Mailer
import io.quarkus.qute.Location
import io.quarkus.qute.Template
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.ConfirmationMailer
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.CONFIRMATION_LINK_VALIDITY
import jandaira.accounts.domain.ConfirmationToken
import org.eclipse.microprofile.config.inject.ConfigProperty

const val CONFIRMATION_SUBJECT = "Confirme seu e-mail na Jandaira"

/** A página do link é da história 1.2. O código vai depois do `#`: o navegador não o envia a nenhum servidor. */
const val CONFIRMATION_PATH = "/confirmar-email#"

/** A mensagem em HTML e em texto puro. O Qute escapa o nome no HTML. */
@ApplicationScoped
class QuteConfirmationMailer(
    private val mailer: Mailer,
    @Location("emails/confirmation.html") private val html: Template,
    @Location("emails/confirmation.txt") private val text: Template,
    @ConfigProperty(name = "jandaira.endereco-publico") private val publicAddress: String,
) : ConfirmationMailer {
    override fun send(recipient: AccountContact, token: ConfirmationToken) {
        val link = publicAddress.trimEnd('/') + CONFIRMATION_PATH + token.value
        val mail = Mail.withHtml(recipient.email, CONFIRMATION_SUBJECT, render(html, recipient, link))
            .setText(render(text, recipient, link))
        mailer.send(mail)
    }

    private fun render(template: Template, recipient: AccountContact, link: String) =
        template.data("name", recipient.name).data("link", link).data("days", CONFIRMATION_LINK_VALIDITY.toDays()).render()
}
