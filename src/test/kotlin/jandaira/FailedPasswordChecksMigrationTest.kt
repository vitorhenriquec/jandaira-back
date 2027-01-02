package jandaira

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A V15 num banco em uso: a contagem começa em zero, sem olhar as tentativas de antes, e as senhas ficam. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class FailedPasswordChecksMigrationTest {
    private val database = MigrationDatabase("migration_v15")

    @Test
    fun `AD-27 accounts created before V15 start with no failure, and keep the password`() {
        database.createEmpty()
        database.migrateTo("14")
        database.execute(
            """
            INSERT INTO accounts.accounts (name, email, password_hash)
            VALUES ('Ana', 'ana@exemplo.com', 'x'), ('Bia', 'bia@exemplo.com', 'y')
            """,
        )
        database.execute(
            """
            INSERT INTO accounts.failed_sign_ins (network_hmac, email_hmac, failed_at)
            SELECT 'rede', 'ana', now() FROM generate_series(1, 120)
            """,
        )

        database.migrateTo("15")

        val startedFromZero = "SELECT count(*) FROM accounts.accounts WHERE failed_password_checks = 0"
        assertEquals(listOf(2), database.queryInts(startedFromZero))
        val samePassword = """
            SELECT count(*) FROM accounts.accounts
            WHERE (email, password_hash) IN (('ana@exemplo.com', 'x'), ('bia@exemplo.com', 'y'))
            """
        assertEquals(listOf(2), database.queryInts(samePassword))
        assertEquals(listOf(120), database.queryInts("SELECT count(*) FROM accounts.failed_sign_ins"))
    }
}
