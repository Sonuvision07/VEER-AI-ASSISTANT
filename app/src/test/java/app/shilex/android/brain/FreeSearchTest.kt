package app.shilex.android.brain

import app.shilex.android.video.PictureFallback
import app.shilex.android.video.VideoJobs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeSearchTest {
    private val duck = """
        <div class="result"><a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fa%3Fx%3D1&amp;rut=abc">Example &amp; <b>News</b></a>
        <a class="result__snippet" href="x">The <b>latest</b> price is 10.</a></div>
        <div class="result"><a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fduckduckgo.com%2Fy.js%3Fad">Ad</a></div>
        <div class="result"><a class="result__a" href="https://b.org/">Second</a><a class="result__snippet">Two</a></div>
    """

    @Test fun parsesDuckDuckGoResultsAndDropsAds() {
        val hits = FreeSearchRules.parseDuck(duck)
        assertEquals(2, hits.size)
        assertEquals("Example & News", hits[0].title)
        assertEquals("https://example.com/a?x=1", hits[0].url)
        assertEquals("The latest price is 10.", hits[0].snippet)
        assertEquals("https://b.org/", hits[1].url)
    }

    @Test fun parsesWikipediaAndSurvivesGarbage() {
        val json = """{"query":{"search":[{"title":"Moon landing","snippet":"The <span>first</span> landing"}]}}"""
        val hit = FreeSearchRules.parseWikipedia(json).single()
        assertEquals("The first landing", hit.snippet)
        assertEquals("https://en.wikipedia.org/wiki/Moon_landing", hit.url)
        assertTrue(FreeSearchRules.parseWikipedia("not json").isEmpty())
        assertTrue(FreeSearchRules.parseDuck("<html>blocked</html>").isEmpty())
    }

    @Test fun cacheRemembersForThirtyMinutesAndIgnoresCaseAndPunctuation() {
        SearchCache.put("Gold price today?", "ok", now = 0)
        assertEquals("ok", SearchCache.get("gold  price TODAY", now = 29 * 60_000L))
        assertNull(SearchCache.get("gold price today", now = 31 * 60_000L))
        assertNull(SearchCache.get("something else", now = 0))
    }

    @Test fun pictureUrlIsEncodedAndPictureCheckRejectsErrorPages() {
        val url = PictureFallback.url("a red fort, sunrise & birds", 3)
        assertTrue(url.startsWith("https://image.pollinations.ai/prompt/a%20red%20fort"))
        assertFalse(" " in url)
        assertTrue(url.endsWith("seed=3"))
        val jpeg = ByteArray(4000).also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }
        assertTrue(PictureFallback.isPicture(jpeg))
        assertFalse(PictureFallback.isPicture("<html>Too many requests</html>".toByteArray()))
        assertFalse(PictureFallback.isPicture(ByteArray(10)))
    }

    @Test fun videoSummaryIsHonestWhenNothingRan() {
        VideoJobs.lastState = "idle"
        assertTrue(VideoJobs.summary().startsWith("No video"))
        VideoJobs.lastState = "failed"; VideoJobs.lastText = "Most pictures failed"; VideoJobs.lastAt = 1000
        assertEquals("failed: Most pictures failed (4 seconds ago)", VideoJobs.summary(now = 5000))
    }
}
