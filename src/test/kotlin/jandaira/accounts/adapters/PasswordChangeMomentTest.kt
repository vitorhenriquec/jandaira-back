package jandaira.accounts.adapters

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant
import java.time.ZoneId

class PasswordChangeMomentTest {
    @ParameterizedTest
    @CsvSource(
        // Em UTC já é outro dia, e depois outro ano.
        "2026-12-28T01:30:00Z, 27/12/2026 às 22h30 (horário de Brasília)",
        "2027-01-01T02:05:00Z, 31/12/2026 às 23h05 (horário de Brasília)",
        "2027-01-01T12:05:00Z, 01/01/2027 às 9h05 (horário de Brasília)",
        "2026-12-27T17:00:00Z, 27/12/2026 às 14h00 (horário de Brasília)",
    )
    fun `E01-REQ-44 the message shows the day and the hour of Brasília`(changedAt: Instant, shown: String) {
        assertEquals(shown, showChangeMoment(changedAt, ZoneId.of("America/Sao_Paulo")))
    }
}
