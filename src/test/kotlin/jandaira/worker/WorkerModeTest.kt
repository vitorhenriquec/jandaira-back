package jandaira.worker

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WorkerModeTest {
    @Test
    fun `without arguments, follows the configuration`() {
        assertTrue(WorkerMode(true, emptyArray()).enabled)
        assertFalse(WorkerMode(false, emptyArray()).enabled)
    }

    @Test
    fun `a command on the server never handles events, even with the worker configured on`() {
        assertFalse(WorkerMode(true, arrayOf("grant-administrator", "ana@exemplo.com")).enabled)
    }
}
