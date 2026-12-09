package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockSourceParsingTest {
    @Test
    fun reopenableSourceUsesTwoPassesAndHonorsLaterBadfilter() {
        var opens = 0
        val engine =
            AdBlockEngine.parseSources {
                opens++
                sequenceOf("! comment", "||ads.example^", "||ads.example^\$badfilter", "||other.example^")
            }
        assertEquals(2, opens)
        assertEquals(3, engine.stats.lines)
        assertFalse(engine.shouldBlock("ads.example", "/", "reader.example"))
        assertTrue(engine.shouldBlock("other.example", "/", "reader.example"))
    }

    @Test
    fun originalApiStillAcceptsOnceConsumedSequence() {
        val engine = AdBlockEngine.parse(sequenceOf("||ads.example^").constrainOnce())
        assertTrue(engine.shouldBlock("ads.example", "/", "reader.example"))
    }
}
