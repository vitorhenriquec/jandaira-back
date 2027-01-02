package jandaira.accounts.domain

import java.time.Instant
import java.util.UUID

/** Quem trocou um papel (AD-29). */
sealed interface RoleChangeAuthor {
    /** Um administrador, pela tela. */
    data class Person(val account: AccountId) : RoleChangeAuthor

    /** Um comando no servidor, com o próprio nome. No histórico, aparece como "Sistema". */
    data class System(val command: String) : RoleChangeAuthor
}

/** Uma troca de papel, como fica no histórico (AD-29). Papel nulo é sem papel. */
class RoleChange(
    val account: AccountId,
    val before: Role?,
    val after: Role?,
    val changedAt: Instant,
    val author: RoleChangeAuthor,
)

/** Uma troca já gravada. O [id] segue a ordem do tempo e diz qual foi a última, mesmo que a hora se repita. */
class RecordedRoleChange(val id: UUID, val change: RoleChange)
