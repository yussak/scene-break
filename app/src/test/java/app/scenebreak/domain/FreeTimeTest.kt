package app.scenebreak.domain

import java.time.LocalTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeTimeTest {
    @Test
    fun `start is inclusive and end is exclusive`() {
        val window = FreeTime(LocalTime.of(18, 0), LocalTime.of(22, 0))
        assertFalse(window.start.minusNanos(1) in window)
        assertTrue(window.start in window)
        assertTrue(window.end.minusNanos(1) in window)
        assertFalse(window.end in window)
    }

    @Test
    fun `overnight includes midnight`() {
        val window = FreeTime(LocalTime.of(22, 0), LocalTime.of(2, 0))
        assertTrue(window.start in window)
        assertTrue(LocalTime.MIDNIGHT in window)
        assertFalse(window.end in window)
        assertFalse(LocalTime.NOON in window)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `equal times are invalid`() {
        FreeTime(LocalTime.NOON, LocalTime.NOON)
    }
}
