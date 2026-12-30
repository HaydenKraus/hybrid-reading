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
    fun hostOnlyRulesUseActualHostnameWithPortsAndEmptyPaths() {
        val engine = engine("||ads.example^")
        assertTrue(engine.shouldBlock("ads.example", "", "news.net", requestUrl = "https://ads.example"))
        assertTrue(engine.shouldBlock("ads.example", "/", "news.net", requestUrl = "https://ads.example:8443/"))
        assertTrue(engine.shouldBlock("cdn.ads.example", "", "news.net"))
        assertFalse(engine.shouldBlock("notads.example", "/", "news.net"))
        assertFalse(engine.shouldBlock("ads.example.evil", "/", "news.net"))
        assertFalse(engine.shouldBlock("example", "/", "news.net"))
    }

    @Test
    fun endAnchoredHostRuleRetainsUrlMatching() {
        val engine = engine("||ads.example^|")
        assertTrue(engine.shouldBlock("ads.example", "", "news.net", requestUrl = "https://ads.example"))
        assertFalse(engine.shouldBlock("ads.example", "/banner.js", "news.net"))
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
        val engine =
            engine(
                "||a.example.com^\$redirect=noopjs",
                "||b.example.com^\$replace=/ads//",
                "/banner[0-9]+/",
                "##+js(aopr)",
            )
        assertFalse(engine.shouldBlock("a.example.com", "/", "news.net"))
        assertEquals(4, engine.stats.skippedRules)
    }

    @Test
    fun domainRestrictionsIncludeAndExcludeSubdomains() {
        val engine = engine("||ads.example^\$domain=news.net|~safe.news.net")
        assertTrue(engine.shouldBlock("ads.example", "/", "www.news.net"))
        assertFalse(engine.shouldBlock("ads.example", "/", "safe.news.net"))
        assertFalse(engine.shouldBlock("ads.example", "/", "notnews.net"))
        assertFalse(engine.shouldBlock("ads.example", "/", null))
    }

    @Test
    fun typesAreNeverGuessedAndNegativeTypesAreRespected() {
        val engine = engine("||ads.example^\$script", "||images.example^\$~image")
        assertTrue(engine.shouldBlock("ads.example", "/", "news.net", "script"))
        assertFalse(engine.shouldBlock("ads.example", "/", "news.net", "image"))
        assertFalse(engine.shouldBlock("ads.example", "/", "news.net"))
        assertFalse(engine.shouldBlock("images.example", "/", "news.net", "image"))
        assertFalse(engine.shouldBlock("images.example", "/", "news.net"))
        assertTrue(engine.shouldBlock("images.example", "/", "news.net", "script"))
    }

    @Test
    fun unknownPartyDoesNotApplyPartyRules() {
        val engine = engine("||ads.example^\$third-party", "||own.example^\$~third-party")
        assertFalse(engine.shouldBlock("ads.example", "/", null))
        assertFalse(engine.shouldBlock("own.example", "/", "news.net"))
        assertTrue(engine.shouldBlock("own.example", "/", "own.example"))
    }

    @Test
    fun genericPatternsAndUrlAnchorsMatch() {
        val engine = engine("/advertisement/*.js|", "|http://legacy.example/ad^", "||cdn.example/banner^")
        assertTrue(engine.shouldBlock("news.net", "/advertisement/banner.js", "news.net"))
        assertFalse(engine.shouldBlock("news.net", "/advertisement/banner.js?ok=1", "news.net"))
        assertTrue(engine.shouldBlock("legacy.example", "/ad", "news.net", requestUrl = "http://legacy.example/ad"))
        assertFalse(engine.shouldBlock("legacy.example", "/ad", "news.net"))
        assertTrue(engine.shouldBlock("cdn.example", "/banner", "news.net"))
        assertTrue(engine.shouldBlock("cdn.example", "/banner?x", "news.net"))
        assertFalse(engine.shouldBlock("cdn.example", "/banner_name", "news.net"))
        assertFalse(engine.shouldBlock("cdn.example", "/bannerName", "news.net"))
        assertFalse(engine.shouldBlock("cdn.example.evil", "/banner", "news.net"))
    }

    @Test
    fun patternsAreCaseInsensitiveUnlessRequested() {
        val engine = engine("/adServer.js", "/CaseSensitive.js\$match-case")
        assertTrue(engine.shouldBlock("news.net", "/ADSERVER.JS", "news.net"))
        assertTrue(engine.shouldBlock("news.net", "/CaseSensitive.js", "news.net"))
        assertFalse(engine.shouldBlock("news.net", "/casesensitive.js", "news.net"))
    }

    @Test
    fun importantRulesOverrideOrdinaryExceptions() {
        val blocked = engine("||ads.example^\$important", "@@||ads.example^")
        assertTrue(blocked.shouldBlock("ads.example", "/", "news.net"))
        val allowed = engine("||ads.example^\$important", "@@||ads.example^\$important")
        assertFalse(allowed.shouldBlock("ads.example", "/", "news.net"))
    }

    @Test
    fun badfilterDisablesOnlyIdenticalRule() {
        val engine = engine("||ads.example^", "||ads.example^\$badfilter", "||other.example^")
        assertFalse(engine.shouldBlock("ads.example", "/", "news.net"))
        assertTrue(engine.shouldBlock("other.example", "/", "news.net"))
    }

    @Test
    fun cosmeticNegativeDomainsAndSubdomainExceptionsWin() {
        val engine = engine("~safe.news.net##.ad", "news.net##.promo", "sub.news.net#@#.promo")
        assertTrue(engine.cosmeticCss("news.net").contains(".ad{"))
        assertFalse(engine.cosmeticCss("safe.news.net").contains(".ad{"))
        assertFalse(engine.cosmeticCss("sub.news.net").contains(".promo"))
        assertTrue(engine.cosmeticCss("news.net").contains(".promo"))
    }

    @Test
    fun cosmeticRulesAreIsolatedAndCannotInjectDeclarations() {
        val engine = engine("##.valid", "##.unknown:fake-pseudo", "##.another", "##.bad{color:red}")
        val css = engine.cosmeticCss("example.com")
        assertTrue(css.contains(".valid{display:none!important}"))
        assertTrue(css.contains(".another{display:none!important}"))
        assertFalse(css.contains("color:red"))
        assertFalse(css.contains(".valid,.unknown"))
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
    fun genericHidePageExceptionKeepsDomainSpecificHiding() {
        val engine =
            engine(
                "##.generic",
                "~safe.example##.negative-domains",
                "stalker-mods.su##.specific",
                "@@||stalker-mods.su^\$generichide",
            )
        val css = engine.cosmeticCss("www.stalker-mods.su")
        assertFalse(css.contains(".generic"))
        assertFalse(css.contains(".negative-domains"))
        assertTrue(css.contains(".specific"))
        assertTrue(engine.cosmeticCss("other.example").contains(".generic"))
    }

    @Test
    fun genericHideDomainOptionAppliesOnlyToListedPages() {
        val engine =
            engine(
                "##.ad",
                "howtogeek.com##.specific",
                "@@\$generichide,domain=howtogeek.com|makeuseof.com|xda-developers.com|~safe.howtogeek.com",
            )
        assertEquals(".specific{display:none!important}", engine.cosmeticCss("www.howtogeek.com"))
        assertEquals("", engine.cosmeticCss("xda-developers.com"))
        assertTrue(engine.cosmeticCss("safe.howtogeek.com").contains(".ad"))
        assertTrue(engine.cosmeticCss("other.example").contains(".ad"))
        assertTrue(engine.cosmeticCss(null).contains(".ad"))
    }

    @Test
    fun elementHidingExceptionDisablesAllCosmeticRulesOnly() {
        val engine =
            engine(
                "##.generic",
                "news.example##.specific",
                "||ads.example^",
                "@@||news.example^\$elemhide",
            )
        assertEquals("", engine.cosmeticCss("news.example"))
        assertTrue(engine.shouldBlock("ads.example", "/", "news.example"))
    }

    @Test
    fun documentPageExceptionDisablesNetworkAndCosmeticFiltering() {
        val engine =
            engine(
                "##.generic",
                "yakitoriya.ru##.specific",
                "||ads.example^",
                "@@||yakitoriya.ru^\$document,~3p",
            )
        assertEquals("", engine.cosmeticCss("www.yakitoriya.ru"))
        assertFalse(engine.shouldBlock("ads.example", "/", "www.yakitoriya.ru"))
        assertTrue(engine.shouldBlock("ads.example", "/", "other.example"))
        assertTrue(engine.shouldBlock("ads.example", "/", null))
    }

    @Test
    fun documentPageExceptionDisablesImportantToo() {
        val engine = engine("||ads.example^\$important", "@@||news.example^\$document")
        assertFalse(engine.shouldBlock("ads.example", "/", "news.example"))
        val important = engine("||ads.example^\$important", "@@||news.example^\$document,important")
        assertFalse(important.shouldBlock("ads.example", "/", "news.example"))
    }

    @Test
    fun unsupportedPageExceptionsCannotDisableEntireSite() {
        val engine =
            engine(
                "##.generic",
                "||ads.example^",
                "@@||news.example/article\$generichide",
                "@@||news.example/article\$document",
                "@@||news.example^\$elemhide,third-party",
                "@@||news.example^\$generichide,redirect=noopjs",
            )
        assertTrue(engine.cosmeticCss("news.example").contains(".generic"))
        assertTrue(engine.shouldBlock("ads.example", "/", "news.example"))
    }

    @Test
    fun asciiTokenFastPathAndUnicodeFallbackMatchTheSameRules() {
        val engine = engine("/BannerAd.js", "/реклама.js")
        assertTrue(engine.shouldBlock("news.net", "/x/BANNERAD.JS", "news.net"))
        assertTrue(engine.shouldBlock("news.net", "/bannerad.js?q=привет", "news.net"))
        assertFalse(engine.shouldBlock("news.net", "/banner-other.js", "news.net"))
        assertTrue(engine.shouldBlock("news.net", "/реклама.js", "news.net"))
        assertTrue(engine.shouldBlock("news.net", "/x/РЕКЛАМА.js", "news.net"))
    }

    @Test
    fun realListsParse() {
        val dir = File("src/main/assets/adblock")
        val files = dir.listFiles().orEmpty().filter { it.extension == "txt" }.sortedBy { it.name }
        assertEquals(4, files.size)
        assertTrue(files.any { it.name == "easyprivacy.txt" })
        assertTrue(files.any { it.name == "adguard-mobile.txt" })
        val lines = files.flatMap { file -> file.useLines { it.toList() } }
        val engine = AdBlockEngine.parse(lines.asSequence())
        assertTrue("доменов: ${engine.stats.hostRules}", engine.stats.hostRules > 45_000)
        assertTrue("косметических: ${engine.stats.cosmeticRules}", engine.stats.cosmeticRules > 20_000)
        assertTrue("пропущено: ${engine.stats.skippedRules}", engine.stats.skippedRules < 20_000)
        assertTrue(engine.shouldBlock("adservicemedia.dk", "/", "example.com"))
        assertTrue(engine.shouldBlock("cdn.adservicemedia.dk", "/ad.js", "example.com"))
        assertTrue(engine.shouldBlock("www.google-analytics.com", "/analytics.js", "example.com"))
        assertFalse(engine.shouldBlock("example.com", "/", "example.com"))
        val css = engine.cosmeticCss("example.com")
        assertTrue("CSS подозрительно короткий: ${css.length}", css.length > 10_000)
        assertTrue(css.endsWith("{display:none!important}"))
        println(
            "AdBlock: ${engine.stats.hostRules + engine.stats.pathRules} network, " +
                "${engine.stats.cosmeticRules} cosmetic, ${engine.stats.skippedRules} unsupported",
        )
    }
}
