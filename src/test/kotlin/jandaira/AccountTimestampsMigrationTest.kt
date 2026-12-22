package jandaira

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A V7 num banco que já tem contas: cada conta existente recebe `updated_at`, e o gatilho fica ligado. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class AccountTimestampsMigrationTest {
    private val database = MigrationDatabase("migration_v7")

    @Test
    fun `accounts created before V7 get updated_at`() {
        database.createEmpty()
        database.migrateTo("6")
        database.execute(
            """
            INSERT INTO accounts.accounts (name, email, password_hash)
            VALUES ('Ana', 'ana@exemplo.com', 'x'), ('Bia', 'bia@exemplo.com', 'y')
            """,
        )

        database.migrateTo("7")

        val accountsAndStamped =
            "SELECT count(*), count(*) FILTER (WHERE updated_at >= created_at) FROM accounts.accounts"
        assertEquals(listOf(2, 2), database.queryInts(accountsAndStamped))
        val trigger = """
            SELECT count(*) FROM pg_trigger
            WHERE tgname = 'accounts_set_updated_at' AND tgrelid = 'accounts.accounts'::regclass
            """
        assertEquals(listOf(1), database.queryInts(trigger))
    }
}
