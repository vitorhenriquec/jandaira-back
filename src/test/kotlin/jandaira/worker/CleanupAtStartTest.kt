package jandaira.worker

import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.QuarkusTestProfile.TestResourceEntry
import io.quarkus.test.junit.TestProfile
import jakarta.inject.Inject
import jandaira.ServicesTestResource
import jandaira.accounts.ManualClock
import jandaira.eventually
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration

/** O worker liga com linhas já vencidas. O intervalo é curto, mas maior que a espera pela primeira limpeza. */
class ExpiredDataAtStart : QuarkusTestProfile {
    override fun getConfigOverrides() = mapOf(
        "quarkus.flyway.locations" to MIGRATIONS_WITH_EXPIRED_DATA,
        "jandaira.worker.cleanup-every" to "15s",
    )

    override fun testResources() = listOf(TestResourceEntry(ServicesTestResource::class.java))
}

@QuarkusTest
@TestProfile(ExpiredDataAtStart::class)
class CleanupAtStartTest {
    @Inject
    lateinit var expiredData: ExpiredData

    @Inject
    lateinit var clock: ManualClock

    @Test
    fun `AD-34 what expired before the start leaves at the start, and what expires later leaves in a later round`() {
        eventually("sair ao ligar", Duration.ofSeconds(8)) { expiredData.countFromStart().takeIf { it == 0 } }

        val later = listOf(expiredData.failedSignIn(clock.instant() - Duration.ofHours(23)))
        assertEquals(later, expiredData.remaining("accounts.failed_sign_ins", later))
        clock.advance(Duration.ofHours(2))

        eventually("sair na rodada seguinte", Duration.ofSeconds(40)) {
            expiredData.remaining("accounts.failed_sign_ins", later).takeIf { it.isEmpty() }
        }
    }
}
