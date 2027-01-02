package jandaira

import io.quarkus.test.common.WithTestResource
import io.quarkus.test.junit.QuarkusTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A V16 num banco em uso: uma troca de antes do aviso não tem evento, então não pode parecer um aviso pendente. */
@QuarkusTest
@WithTestResource(ServicesTestResource::class)
class PasswordChangeNoticesMigrationTest {
    private val database = MigrationDatabase("migration_v16")

    @Test
    fun `E01-REQ-44 only the requests used before V16 are marked, with the moment of the change`() {
        database.createEmpty()
        database.migrateTo("15")
        database.execute(
            """
            INSERT INTO accounts.password_reset_requests (email_hmac, requested_at, used_at)
            VALUES ('usado', now() - interval '2 days', now() - interval '1 day'), ('sem uso', now(), NULL)
            """,
        )

        database.migrateTo("16")

        val usedAndUnused = """
            SELECT count(*) FILTER (WHERE email_hmac = 'usado' AND change_notice_sent_at = used_at),
                   count(*) FILTER (WHERE email_hmac = 'sem uso' AND change_notice_sent_at IS NULL)
            FROM accounts.password_reset_requests
            """
        assertEquals(listOf(1, 1), database.queryInts(usedAndUnused))
    }
}
