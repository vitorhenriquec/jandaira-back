package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.Sessions
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionTokenHash

// A conta vem na mesma consulta: quem lê a sessão sempre precisa do nome, do e-mail, se ele está confirmado e do
// papel. Lidos a cada pedido, a confirmação feita em outro aparelho e o papel dado agora valem no pedido seguinte
// (AD-16): o cookie leva só o código.
private const val SESSION_WITH_ACCOUNT = "from SessionEntity session join fetch session.account where session.tokenHash = ?1"

@ApplicationScoped
class PanacheSessions(private val entities: SessionEntities) : Sessions {
    override fun open(account: AccountId, tokenHash: SessionTokenHash) {
        // Só a referência: a conta já existe, e não precisa ser lida para ganhar uma sessão.
        val owner = entities.getEntityManager().getReference(AccountEntity::class.java, account.value)
        entities.persist(SessionEntity(tokenHash.bytes, owner))
    }

    override fun find(tokenHash: SessionTokenHash): Session? =
        entities.find(SESSION_WITH_ACCOUNT, tokenHash.bytes).firstResult()?.let(::toSession)

    override fun close(tokenHash: SessionTokenHash) {
        entities.delete("tokenHash = ?1", tokenHash.bytes)
    }

    override fun closeAllOf(account: AccountId) {
        entities.delete("account.id = ?1", account.value)
    }

    private fun toSession(entity: SessionEntity): Session {
        val account = entity.account
        return Session(
            AccountId(checkNotNull(account.id)), account.name, account.email, account.emailConfirmedAt != null,
            account.role?.let(Role::valueOf),
        )
    }
}
