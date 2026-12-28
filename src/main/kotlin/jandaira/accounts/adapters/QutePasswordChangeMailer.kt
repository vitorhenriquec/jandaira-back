package jandaira.accounts.adapters

import io.quarkus.mailer.Mail
import io.quarkus.mailer.Mailer
import io.quarkus.qute.Location
import io.quarkus.qute.Template
import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.PasswordChangeMailer
import jandaira.accounts.domain.AccountContact
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

const val PASSWORD_CHANGED_SUBJECT = "Sua senha foi trocada"

private val DAY_AND_HOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' H'h'mm")

/** Como "27/12/2026 às 9h05 (horário de Brasília)". */
internal fun showChangeMoment(changedAt: Instant, zone: ZoneId): String =
    "${DAY_AND_HOUR.format(changedAt.atZone(zone))} (horário de Brasília)"

/** A mensagem em HTML e em texto puro, sem botão nem link: quem não trocou a senha abre a Jandaira por conta própria. */
@ApplicationScoped
class QutePasswordChangeMailer(
    private val mailer: Mailer,
    private val zone: ZoneId,
    @Location("emails/password-changed.html") private val html: Template,
    @Location("emails/password-changed.txt") private val text: Template,
) : PasswordChangeMailer {
    override fun sendPasswordChanged(recipient: AccountContact, changedAt: Instant) {
        val moment = showChangeMoment(changedAt, zone)
        val mail = Mail.withHtml(recipient.email, PASSWORD_CHANGED_SUBJECT, render(html, moment))
            .setText(render(text, moment))
        mailer.send(mail)
    }

    private fun render(template: Template, moment: String) = template.data("moment", moment).render()
}
