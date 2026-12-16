package jandaira.accounts.domain

import java.time.Instant

/**
 * Uma troca de papel, como fica no histórico (AD-29). Por enquanto, só um comando troca papéis, e ele aparece como
 * "Sistema", com o próprio nome.
 */
class RoleChange(
    val account: AccountId,
    val before: Role?,
    val after: Role,
    val changedAt: Instant,
    val systemAuthor: String,
)
