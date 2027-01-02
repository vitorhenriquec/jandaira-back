package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import jandaira.accounts.application.Sessions
import jandaira.accounts.domain.AccountId
import jandaira.accounts.domain.Role
import jandaira.accounts.domain.SESSION_USE_INTERVAL
import jandaira.accounts.domain.Session
import jandaira.accounts.domain.SessionTokenHash
import java.time.Instant

// A conta vem na mesma consulta: quem lê a sessão sempre precisa do nome, do e-mail, se ele está confirmado e do
// papel. Lidos a cada pedido, a confirmação feita em outro aparelho e o papel dado agora valem no pedido seguinte
// (AD-16): o cookie leva só o código.
private const val SESSION_WITH_ACCOUNT = "from SessionEntity session join fetch session.account where session.tokenHash = ?1"

@ApplicationScoped
class PanacheSessions(private val entities: SessionEntities) : Sessions {
    override fun open(account: AccountId, tokenHash: SessionTokenHash, at: Instant) {
        // Só a referência: a conta já existe, e não precisa ser lida para ganhar uma sessão.
        val owner = entities.getEntityManager().getReference(AccountEntity::class.java, account.value)
        entities.persist(SessionEntity(tokenHash.bytes, owner, at))
    }

    override fun find(tokenHash: SessionTokenHash): Session? =
        entities.find(SESSION_WITH_ACCOUNT, tokenHash.bytes).firstResult()?.let(::toSession)

    // A mesma regra de Session.isUseNoteDue, dentro do update: de dois pedidos ao mesmo tempo, só um muda a linha.
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    override fun noteUse(tokenHash: SessionTokenHash, at: Instant) {
        entities.update(
            "lastUsedAt = ?1 where tokenHash = ?2 and lastUsedAt <= ?3", at, tokenHash.bytes, at - SESSION_USE_INTERVAL,
        )
    }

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
            account.role?.let(Role::valueOf), entity.lastUsedAt,
        )
    }
}
