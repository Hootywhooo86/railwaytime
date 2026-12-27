package app.railwaytime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetFitTest {
    @Test fun tallWidgetShowsEverythingAtTheSizeAskedFor() {
        assertEquals(WidgetFit(1f, before = true, after = 2, strip = true), WidgetFit.of(360, 1f))
    }

    @Test fun shorterWidgetDropsExtrasBeforeShrinkingText() {
        val f = WidgetFit.of(290, 1f)
        assertEquals(1f, f.scale, 0f)
        assertEquals(1, f.after)
        assertFalse(f.strip)
    }

    @Test fun neverTallerThanTheWidget() {
        for (h in 180..500 step 5) for (step in listOf(0.68f, 0.9f, 1f, 1.33f)) {
            val f = WidgetFit.of(h, step)
            assertTrue("$h dp at $step needs ${f.height()}", f.height() <= h + 0.1f)
            assertTrue(f.scale <= step)
        }
    }
}
