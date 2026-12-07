package app.hybridreading

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerVersionTest {
    @Test
    fun hotfixIsNewerThanThreePartRelease() {
        assertTrue(UpdateChecker.isNewer("2.1.5.1", "2.1.5"))
        assertFalse(UpdateChecker.isNewer("2.1.5", "2.1.5.1"))
    }

    @Test
    fun partsAreComparedNumericallyAndNextReleaseWins() {
        assertTrue(UpdateChecker.isNewer("2.1.5.10", "2.1.5.2"))
        assertTrue(UpdateChecker.isNewer("2.1.6", "2.1.5.1"))
    }

    @Test
    fun missingZeroPartDoesNotCreateAnUpdate() {
        assertFalse(UpdateChecker.isNewer("2.1.5.0", "2.1.5"))
        assertFalse(UpdateChecker.isNewer("2.1.5.1", "2.1.5.1"))
    }
}
