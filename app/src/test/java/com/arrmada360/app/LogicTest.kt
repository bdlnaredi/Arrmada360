package com.arrmada360.app

import com.arrmada360.app.api.ClipFinder
import com.arrmada360.app.api.DlItem
import com.arrmada360.app.api.trackerHost
import com.arrmada360.app.notify.SeedRules
import com.arrmada360.app.notify.SpeedSchedule
import com.arrmada360.app.ui.humanBytes
import com.arrmada360.app.ui.parseDate
import com.arrmada360.app.ui.screens.HnrRule
import com.arrmada360.app.ui.screens.HnrRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Checks that run on every GitHub build. If one fails, the build stops before a broken APK is published.
 * Each test covers logic that decides something for you (deleting torrents, switching speeds, warning about hit-and-runs).
 */
class LogicTest {

    private fun torrent(done: Boolean = true, ratio: Double = 0.0, seedHours: Long = 0, category: String = "", tracker: String = "") =
        DlItem(id = "abc", name = "Some.Release", progress = if (done) 1f else 0.5f, state = "", paused = false, done = done,
            dlSpeed = 0, upSpeed = 0, size = 1000, eta = 0, category = category, ratio = ratio, seedTime = seedHours * 3600, tracker = tracker)

    // ---------------- speed scheduler
    @Test fun speedWindowSameDay() {
        assertTrue(SpeedSchedule.windowContains(9 * 60, 23 * 60, 12 * 60))
        assertFalse(SpeedSchedule.windowContains(9 * 60, 23 * 60, 23 * 60))   // end is exclusive
        assertFalse(SpeedSchedule.windowContains(9 * 60, 23 * 60, 8 * 60 + 59))
    }

    @Test fun speedWindowAcrossMidnight() {
        assertTrue(SpeedSchedule.windowContains(23 * 60, 7 * 60, 23 * 60 + 30))
        assertTrue(SpeedSchedule.windowContains(23 * 60, 7 * 60, 3 * 60))
        assertFalse(SpeedSchedule.windowContains(23 * 60, 7 * 60, 12 * 60))
    }

    // ---------------- seeding manager (decides what gets removed)
    @Test fun seedRuleNeverTouchesUnfinished() {
        assertFalse(SeedRules.matches(torrent(done = false, ratio = 9.0, seedHours = 9999), 1f, 1, "either", ""))
    }

    @Test fun seedRuleModes() {
        val highRatio = torrent(ratio = 2.5, seedHours = 1)
        val longSeed = torrent(ratio = 0.2, seedHours = 24 * 20)
        assertTrue(SeedRules.matches(highRatio, 2f, 14, "ratio", ""))
        assertFalse(SeedRules.matches(longSeed, 2f, 14, "ratio", ""))
        assertTrue(SeedRules.matches(longSeed, 2f, 14, "days", ""))
        assertFalse(SeedRules.matches(highRatio, 2f, 14, "days", ""))
        assertTrue(SeedRules.matches(highRatio, 2f, 14, "either", ""))
        assertTrue(SeedRules.matches(longSeed, 2f, 14, "either", ""))
    }

    @Test fun seedRuleUnknownSeedTimeIsNotEnough() {
        val unknown = torrent(ratio = 0.1).copy(seedTime = -1)
        assertFalse(SeedRules.matches(unknown, 2f, 1, "days", ""))
    }

    @Test fun seedRuleCategoryFilter() {
        val t = torrent(ratio = 5.0, category = "tv-sonarr")
        assertTrue(SeedRules.matches(t, 1f, 1, "ratio", "movies, TV-Sonarr"))
        assertFalse(SeedRules.matches(t, 1f, 1, "ratio", "movies"))
    }

    // ---------------- hit-and-run protection
    @Test fun hitAndRunRisk() {
        val rule = HnrRule(1.0, 72)
        assertTrue(HnrRules.atRisk(torrent(ratio = 0.3, seedHours = 10), rule))
        assertFalse(HnrRules.atRisk(torrent(ratio = 1.0, seedHours = 0), rule))
        assertFalse(HnrRules.atRisk(torrent(ratio = 0.1, seedHours = 72), rule))
        assertFalse(HnrRules.atRisk(torrent(done = false), rule))
    }

    // ---------------- tracker names (and passkeys stay hidden)
    @Test fun trackerHostStripsPasskeyAndSubdomain() {
        assertEquals("iptorrents.com", trackerHost("https://ssl.empirehost.me.iptorrents.com/announce?passkey=SECRET"))
        assertEquals("avistaz.to", trackerHost("https://tracker.avistaz.to:2096/abcdef/announce"))
        assertEquals("example.co.uk", trackerHost("http://t.example.co.uk/announce"))
        assertEquals("", trackerHost(""))
    }

    // ---------------- link detection for "open in Arrmada360"
    @Test fun titleLinks() {
        assertTrue(ClipFinder.isTitleLink("https://www.imdb.com/title/tt0111161/"))
        assertTrue(ClipFinder.isTitleLink("Watch this https://www.themoviedb.org/tv/1399-game-of-thrones"))
        assertFalse(ClipFinder.isTitleLink("https://www.imdb.com/name/nm0000151/"))
        assertFalse(ClipFinder.isTitleLink("magnet:?xt=urn:btih:abc"))
    }

    // ---------------- formatting
    @Test fun bytes() {
        assertEquals("–", humanBytes(-1))
        assertEquals("512 B", humanBytes(512))
        assertEquals("1.0 KB", humanBytes(1024))
        assertEquals("1.5 GB", humanBytes(1610612736))
    }

    @Test fun dates() {
        assertEquals(LocalDate.of(2026, 12, 25), parseDate("2026-12-25"))
        assertNull(parseDate("not a date"))
    }
}
