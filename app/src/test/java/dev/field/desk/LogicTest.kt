package dev.field.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {

    private data class F(override val label: String) : Findable

    // ------------------------------------------------------------ theme

    @Test fun themeModes() {
        assertTrue(ThemeLogic.isDark(ThemeMode.System, true, 0, 0, 0))
        assertFalse(ThemeLogic.isDark(ThemeMode.System, false, 0, 0, 0))
        assertTrue(ThemeLogic.isDark(ThemeMode.Dark, false, 0, 0, 0))
        assertFalse(ThemeLogic.isDark(ThemeMode.Light, true, 0, 0, 0))
    }

    @Test fun scheduleWrapsPastMidnight() {
        val from = 20 * 60
        val to = 7 * 60
        assertTrue(ThemeLogic.isDark(ThemeMode.Schedule, false, 23 * 60, from, to))
        assertTrue(ThemeLogic.isDark(ThemeMode.Schedule, false, 3 * 60, from, to))
        assertFalse(ThemeLogic.isDark(ThemeMode.Schedule, true, 7 * 60, from, to))
        assertFalse(ThemeLogic.isDark(ThemeMode.Schedule, true, 12 * 60, from, to))
        assertTrue(ThemeLogic.isDark(ThemeMode.Schedule, false, 20 * 60, from, to))
    }

    @Test fun scheduleSameDayAndEmpty() {
        assertTrue(ThemeLogic.inWindow(13 * 60, 12 * 60, 14 * 60))
        assertFalse(ThemeLogic.inWindow(14 * 60, 12 * 60, 14 * 60))
        assertFalse(ThemeLogic.inWindow(5, 600, 600))
    }

    // ------------------------------------------------------------ search

    @Test fun searchRanksStartThenWordThenContainsThenInitials() {
        val items = listOf(F("Display settings"), F("Play Store"), F("Displaycal"), F("Gmail"), F("Disco"), F("Wi-Fi settings"))
        assertEquals(listOf("Disco", "Display settings", "Displaycal"), Search.rank("dis", items).map { it.label })
        // word start beats substring: "Play Store" (word) before "Display settings" (contains "play")
        assertEquals(listOf("Play Store", "Display settings", "Displaycal"), Search.rank("play", items).map { it.label })
        // initials
        assertEquals(listOf("Display settings"), Search.rank("ds", items).map { it.label })
        // hyphen splits words
        assertEquals(listOf("Wi-Fi settings"), Search.rank("fi", items).map { it.label })
    }

    @Test fun searchIgnoresCaseAndSpace() {
        val items = listOf(F("TALLY"), F("Tape"))
        assertEquals(listOf("TALLY"), Search.rank("  tAl ", items).map { it.label })
        assertTrue(Search.rank("   ", items).isEmpty())
        assertNull(Search.score("x", "tally"))
    }

    @Test fun alphaSections() {
        val s = Alpha.sections(listOf(F("cal"), F("1Password"), F("Bank"), F("árbol"), F("Clock"), F("abc")))
        assertEquals(listOf("A", "B", "C", "#"), s.map { it.letter })
        assertEquals(listOf("cal", "Clock"), s[2].items.map { it.label })
        assertEquals(listOf("1Password", "árbol"), s[3].items.map { it.label })
    }

    // ------------------------------------------------------------ windows

    private val work = Bounds(0, 0, 2560, 1400)

    @Test fun windowsFitInsideWorkArea() {
        for (shape in WindowShape.entries) for (density in listOf(1f, 2f, 3.5f)) for (n in 0..12) {
            val b = WindowPlanner.boundsFor(shape, work, density, n)
            assertTrue("$shape $density $n $b", b.left >= work.left && b.top >= work.top && b.right <= work.right && b.bottom <= work.bottom)
            assertTrue(b.width > 0 && b.height > 0)
        }
        // A tiny screen still gives a valid window.
        val small = WindowPlanner.boundsFor(WindowShape.Wide, Bounds(0, 0, 100, 100), 2f)
        assertTrue(small.width >= 1 && small.height >= 1)
    }

    @Test fun kitShapes() {
        assertEquals(WindowShape.Tall, WindowPlanner.shapeFor("dev.field.page"))
        assertEquals(WindowShape.Small, WindowPlanner.shapeFor("dev.field.tally"))
        assertEquals(WindowShape.Wide, WindowPlanner.shapeFor("dev.field.cal"))
        assertEquals(WindowShape.Default, WindowPlanner.shapeFor("com.example"))

        val tall = WindowPlanner.boundsFor(WindowShape.Tall, work, 1f)
        val small = WindowPlanner.boundsFor(WindowShape.Small, work, 1f)
        val wide = WindowPlanner.boundsFor(WindowShape.Wide, work, 1f)
        assertTrue(tall.height > tall.width)
        assertTrue(small.width < tall.width && small.height < tall.height)
        assertTrue(wide.width > wide.height)
    }

    @Test fun cascadeShiftsAndCycles() {
        val a = WindowPlanner.boundsFor(WindowShape.Small, work, 1f, 0)
        val b = WindowPlanner.boundsFor(WindowShape.Small, work, 1f, 1)
        val g = WindowPlanner.boundsFor(WindowShape.Small, work, 1f, 6)
        assertEquals(a.left + 32, b.left)
        assertEquals(a, g)
    }

    // ------------------------------------------------------------ running apps

    private fun ev(pkg: String, kind: Int, t: Long, cls: String = "Main") = RunningApps.Event(pkg, cls, kind, t)

    @Test fun runningKeepsFirstSeenOrderAndTracksActive() {
        val r = RunningApps()
        r.apply(listOf(ev("a", 1, 1), ev("b", 1, 2), ev("a", 2, 3), ev("a", 1, 4)), emptySet())
        assertEquals(listOf("a", "b"), r.open())
        assertEquals("a", r.active())
        r.apply(listOf(ev("a", 2, 5)), emptySet())
        assertNull(r.active())
    }

    @Test fun destroyedRemovesOnlyWhenAllActivitiesGone() {
        val r = RunningApps()
        r.apply(listOf(ev("a", 1, 1, "One"), ev("a", 1, 2, "Two"), ev("a", 24, 3, "Two")), emptySet())
        assertEquals(listOf("a"), r.open())
        r.apply(listOf(ev("a", 24, 4, "One")), emptySet())
        assertTrue(r.open().isEmpty())
        assertEquals(2, r.destroyedSeen)
    }

    @Test fun ignoredDismissedAndDeskFocus() {
        val r = RunningApps()
        r.apply(listOf(ev("dev.field.desk", 1, 1), ev("b", 1, 2), ev("c", 23, 3)), setOf("dev.field.desk"))
        assertEquals(listOf("b", "c"), r.open())
        assertEquals("b", r.active())
        r.deskFocused()
        assertNull(r.active())
        r.dismiss("c")
        assertEquals(listOf("b"), r.open())
        // Opening again puts it at the end, not back in its old slot.
        r.apply(listOf(ev("c", 1, 9)), emptySet())
        assertEquals(listOf("b", "c"), r.open())
    }

    // ------------------------------------------------------------ displays and pins

    @Test fun displayKeyIsStableAndOrientationFree() {
        assertEquals("dell-u2723qe-3840x2160", DisplayKey.of("DELL U2723QE", 3840, 2160))
        assertEquals("dell-u2723qe-3840x2160", DisplayKey.of(" Dell  U2723QE ", 2160, 3840))
        assertEquals("display-1920x1080", DisplayKey.of("***", 1920, 1080))
    }

    @Test fun pins() {
        assertEquals(listOf("a", "b"), Pins.decode("a\n\nb\na\n"))
        assertEquals("a\nb", Pins.encode(listOf("a", "b", "a")))
        assertEquals(listOf("a"), Pins.toggle(listOf("a", "b"), "b"))
        assertEquals(listOf("a", "b", "c"), Pins.toggle(listOf("a", "b"), "c"))
        assertEquals(listOf("b", "a", "c"), Pins.move(listOf("a", "b", "c"), "b", -1))
        assertEquals(listOf("a", "b", "c"), Pins.move(listOf("a", "b", "c"), "a", -1))
        assertEquals(listOf("a", "c", "b"), Pins.move(listOf("a", "b", "c"), "b", +1))
        assertTrue(Pins.decode(null).isEmpty())
    }
}
