package tv.onnow.gamesnight

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun versions() {
        assertTrue(Updater.newer("3.10.0", "3.9.2")); assertTrue(Updater.newer("3.9.3", "3.9.2")); assertTrue(Updater.newer("4.0", "3.9.2"))
        assertFalse(Updater.newer("3.9.2", "3.9.2")); assertFalse(Updater.newer("3.3.0", "3.9.2")); assertFalse(Updater.newer("", "3.9.2"))
    }
    @Test fun usageNamesTheOpenScreen() {
        assertTrue(Usage.titleFor("tv.onnow.gamesnight.MainActivity") == "Choosing a game")
        assertTrue(Usage.titleFor("tv.onnow.monopoly.MainActivity") == "Monopoly")
        assertTrue(Usage.titleFor("tv.onnow.unknown.MainActivity") == "Playing a game")
    }
}
