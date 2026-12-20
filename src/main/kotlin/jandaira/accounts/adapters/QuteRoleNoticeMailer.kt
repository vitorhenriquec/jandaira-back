package jandaira.accounts.adapters

import io.quarkus.mailer.Mail
import io.quarkus.mailer.Mailer
import io.quarkus.qute.Location
import io.quarkus.qute.Template
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.RoleNoticeMailer
import jandaira.accounts.domain.AccountContact
import jandaira.accounts.domain.Role

const val REVIEWER_GRANTED_SUBJECT = "Você agora é Revisor na Jandaira"
const val ADMINISTRATOR_GRANTED_SUBJECT = "Você agora é Administrador na Jandaira"

/** O que muda na mensagem conforme o papel. */
private class RoleNotice(val subject: String, val role: String, val permission: String)

private fun noticeOf(role: Role) = when (role) {
    Role.REVIEWER -> RoleNotice(
        REVIEWER_GRANTED_SUBJECT, "Revisor", "Você já pode dar parecer em aulas de que não participa.",
    )
    Role.ADMINISTRATOR -> RoleNotice(
        ADMINISTRATOR_GRANTED_SUBJECT, "Administrador",
        "Você já pode abrir a Administração. Nessa conta, você não escreve aulas.",
    )
}

/** A mensagem em HTML e em texto puro. O Qute escapa o nome no HTML. */
@ApplicationScoped
class QuteRoleNoticeMailer(
    private val mailer: Mailer,
    @Location("emails/role-granted.html") private val html: Template,
    @Location("emails/role-granted.txt") private val text: Template,
) : RoleNoticeMailer {
    override fun sendRoleGranted(recipient: AccountContact, role: Role) {
        val notice = noticeOf(role)
        val mail = Mail.withHtml(recipient.email, notice.subject, render(html, recipient, notice))
            .setText(render(text, recipient, notice))
        mailer.send(mail)
    }

    private fun render(template: Template, recipient: AccountContact, notice: RoleNotice) =
        template.data("name", recipient.name).data("subject", notice.subject).data("role", notice.role)
            .data("permission", notice.permission).render()
}
