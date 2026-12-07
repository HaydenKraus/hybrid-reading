package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Проверки движка правил: синтетические правила на каждый вид разбора и отдельно
 * настоящий EasyList из ресурсов — он же ловит поломку формата списка.
 */
class AdBlockEngineTest {
    private fun engine(vararg rules: String): AdBlockEngine = AdBlockEngine.parse(rules.asSequence())

    @Test
    fun blocksHostAndItsSubdomains() {
        val engine = engine("||ads.example.com^")
        assertTrue(engine.shouldBlock("ads.example.com", "/", "news.net"))
        assertTrue(engine.shouldBlock("cdn.ads.example.com", "/a.js", "news.net"))
        assertFalse(engine.shouldBlock("example.com", "/", "news.net"))
        assertFalse(engine.shouldBlock("notads.example.com", "/", "news.net"))
    }

    @Test
    fun exceptionWinsOverBlock() {
        val engine = engine("||ads.example.com^", "@@||ads.example.com^")
        assertFalse(engine.shouldBlock("ads.example.com", "/", "news.net"))
    }

    @Test
    fun thirdPartyRuleSkipsOwnResources() {
        val engine = engine("||tracker.example.com^\$third-party")
        assertFalse(engine.shouldBlock("tracker.example.com", "/ping", "example.com"))
        assertTrue(engine.shouldBlock("tracker.example.com", "/ping", "news.net"))
    }

    @Test
    fun blockWithoutOptionAppliesEverywhere() {
        val engine = engine("||tracker.example.com^")
        assertTrue(engine.shouldBlock("tracker.example.com", "/ping", "example.com"))
    }

    @Test
    fun pathRuleMatchesOnlyItsPath() {
        val engine = engine("||cdn.example.com/ad/banner")
        assertTrue(engine.shouldBlock("cdn.example.com", "/ad/banner.js", "news.net"))
        assertFalse(engine.shouldBlock("cdn.example.com", "/ad/other.js", "news.net"))
        assertFalse(engine.shouldBlock("cdn.example.com", "/", "news.net"))
    }

    @Test
    fun unsupportedRulesAreSkipped() {
        val rules =
            listOf(
                "||a.example.com^\$script",
                "||b.example.com^\$domain=news.net",
                "||c.example.com^\$~third-party",
                "/banner/big.gif",
                "|https://d.example.com/ad.js",
                "##+js(aopr)",
            )
        val engine = AdBlockEngine.parse(rules.asSequence())
        assertFalse(engine.shouldBlock("a.example.com", "/", "news.net"))
        assertFalse(engine.shouldBlock("b.example.com", "/", "news.net"))
        assertFalse(engine.shouldBlock("c.example.com", "/", "news.net"))
        assertEquals(0, engine.stats.hostRules)
        assertEquals(0, engine.stats.pathRules)
        assertEquals(6, engine.stats.skippedRules)
    }

    @Test
    fun cosmeticCssUsesGenericAndSiteRules() {
        val engine = engine("##.ad-slot", "example.com##.promo", "other.net##.only-other")
        val css = engine.cosmeticCss("www.example.com")
        assertTrue(css.contains(".ad-slot"))
        assertTrue(css.contains(".promo"))
        assertFalse(css.contains(".only-other"))
        assertTrue(css.endsWith("{display:none!important}"))
    }

    @Test
    fun cosmeticExceptionRemovesSelector() {
        val engine = engine("##.ad-slot", "#@#.ad-slot", "example.com##.promo")
        assertEquals(".promo{display:none!important}", engine.cosmeticCss("example.com"))
    }

    @Test
    fun cosmeticSkipsProceduralSelectors() {
        val engine = engine("##.ok", "##.bad:style(color:red)", "example.com##.x:has-text(/ads/)")
        assertEquals(".ok{display:none!important}", engine.cosmeticCss("example.com"))
    }

    @Test
    fun sameSiteComparesRegistrableDomain() {
        assertTrue(AdBlockEngine.sameSite("a.example.co.uk", "b.example.co.uk"))
        assertFalse(AdBlockEngine.sameSite("example.com", "example.net"))
        assertTrue(AdBlockEngine.sameSite("ads.example.com", "example.com"))
        assertFalse(AdBlockEngine.sameSite("ads.example.com", "ads.example.net"))
        assertEquals("example.co.uk", AdBlockEngine.registrableDomain("www.example.co.uk"))
    }

    @Test
    fun importantAndAllOptionsKeepRule() {
        val engine =
            engine(
                "||a.example.com^\$important",
                "||b.example.com^\$all",
            )
        assertTrue(engine.shouldBlock("a.example.com", "/", "news.net"))
        assertTrue(engine.shouldBlock("b.example.com", "/", "news.net"))
        assertEquals(0, engine.stats.skippedRules)
    }

    @Test
    fun realListsParse() {
        val dir = File("src/main/assets/adblock")
        val files = dir.listFiles().orEmpty().filter { it.extension == "txt" }.sortedBy { it.name }
        assertTrue("нет файлов правил: ${dir.absolutePath}", files.size >= 2)
        val lines = files.flatMap { file -> file.useLines { it.toList() } }
        val engine = AdBlockEngine.parse(lines.asSequence())
        assertTrue("доменов: ${engine.stats.hostRules}", engine.stats.hostRules > 45_000)
        assertTrue("косметических: ${engine.stats.cosmeticRules}", engine.stats.cosmeticRules > 20_000)
        assertTrue("пропущено: ${engine.stats.skippedRules}", engine.stats.skippedRules < 20_000)
        assertTrue(engine.shouldBlock("adservicemedia.dk", "/", "example.com"))
        assertTrue(engine.shouldBlock("cdn.adservicemedia.dk", "/ad.js", "example.com"))
        assertFalse(engine.shouldBlock("example.com", "/", "example.com"))
        val css = engine.cosmeticCss("example.com")
        assertTrue("CSS подозрительно короткий: ${css.length}", css.length > 10_000)
        assertTrue(css.endsWith("{display:none!important}"))
    }
}
