package app.railwaytime.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AiBriefTest {
    @Test fun containsRulesBoardAndEstimateButNoInitials() {
        val now = LocalDateTime.of(2026, 12, 27, 12, 0)
        val s = BoardSnapshot(
            CatsInfo(status = "AVAILABLE", location = "Home", boardPosition = 3),
            listOf(
                BoardEntry(1, "SSX", null, "HT", false, now.plusHours(10)),
                BoardEntry(2, "DFQ", null, "A0", false, null),
            ),
            listOf(PoolTrain("A1", 27, "Planned", now.withHour(15)), PoolTrain("B2", 27, "Ordered", now.withHour(16))),
        )
        val text = AiBrief.build(s, Predictor.predict(s, now), now, 120, listOf("18 h (branch) by 08:43"))
        assertTrue(text, text.contains("pos 01: HT · return 27 22:00"))
        assertTrue(text, text.contains("A1 27 · Planned 27 15:00 · call 27 13:00"))
        assertTrue(text, text.contains("Likely mine: B2 27, call 27 14:00."))
        assertTrue(text, text.contains("18 h (branch) by 08:43"))
        assertFalse("initials stay private", text.contains("SSX") || text.contains("DFQ"))
    }

    @Test fun liveVersionDescribesTheUserAndHidesInitials() {
        val now = LocalDateTime.of(2026, 12, 27, 12, 0)
        val s = BoardSnapshot(
            CatsInfo(name = "SOMEONE", boardPosition = 2), listOf(BoardEntry(1, "SSX", null, "A0", false, null)),
            listOf(PoolTrain("A1", 27, "Planned", now.withHour(15))),
        )
        val text = AiBrief.build(s, Predictor.predict(s, now), now, 120, live = true, boardReadAt = now.minusMinutes(20))
        assertTrue(text, text.startsWith("The user is a CN railway crew member"))
        assertTrue(text, text.contains("last read from CN at 27 11:40"))
        assertFalse(text.contains("SSX") || text.contains("SOMEONE"))
    }
}
