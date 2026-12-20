package jandaira.accounts.adapters

import io.quarkus.mailer.Mail
import io.quarkus.mailer.Mailer
import io.quarkus.qute.Location
import io.quarkus.qute.Template
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.RoleNoticeMailer
import jandaira.accounts.domain.AccountContact

const val REVIEWER_GRANTED_SUBJECT = "Você agora é Revisor na Jandaira"

/** A mensagem em HTML e em texto puro. O Qute escapa o nome no HTML. */
@ApplicationScoped
class QuteRoleNoticeMailer(
    private val mailer: Mailer,
    @Location("emails/role-granted.html") private val html: Template,
    @Location("emails/role-granted.txt") private val text: Template,
) : RoleNoticeMailer {
    override fun sendReviewerGranted(recipient: AccountContact) {
        val mail = Mail.withHtml(recipient.email, REVIEWER_GRANTED_SUBJECT, render(html, recipient))
            .setText(render(text, recipient))
        mailer.send(mail)
    }

    private fun render(template: Template, recipient: AccountContact) = template.data("name", recipient.name).render()
}
