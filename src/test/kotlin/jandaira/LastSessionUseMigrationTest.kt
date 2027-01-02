package jandaira

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A V18 num banco em uso: as sessões de antes ficam, e os 7 dias delas começam na migração. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class LastSessionUseMigrationTest {
    private val database = MigrationDatabase("migration_v18")

    @Test
    fun `AD-26 the sessions opened before V18 count as used at the migration, and the older API still opens others`() {
        database.createEmpty()
        database.migrateTo("17")
        database.execute("INSERT INTO accounts.accounts (name, email, password_hash) VALUES ('Ana', 'ana@exemplo.com', 'x')")
        database.execute(openSession("antiga", "now() - interval '30 days'"))

        database.migrateTo("18")
        database.execute(openSession("nova", "now()"))

        val usedNow = """
            SELECT count(*) FROM accounts.sessions WHERE last_used_at BETWEEN now() - interval '1 minute' AND now()
            """
        assertEquals(listOf(2), database.queryInts(usedNow))
    }

    @Test
    fun `AD-27 after V18 a request may stay without the HMAC of the e-mail, and the older ones keep theirs`() {
        database.createEmpty()
        database.migrateTo("17")
        database.execute(
            "INSERT INTO accounts.password_reset_requests (email_hmac, requested_at) VALUES ('ana', now()), ('bia', now())",
        )

        database.migrateTo("18")
        database.execute("UPDATE accounts.password_reset_requests SET email_hmac = NULL WHERE email_hmac = 'bia'")

        assertEquals(listOf(2, 1), database.queryInts("SELECT count(*), count(email_hmac) FROM accounts.password_reset_requests"))
    }

    /** Como a API de antes da V18 grava, sem a coluna nova. */
    private fun openSession(token: String, createdAt: String) =
        "INSERT INTO accounts.sessions (token_hash, account_id, created_at) SELECT '$token', id, $createdAt FROM accounts.accounts"
}
