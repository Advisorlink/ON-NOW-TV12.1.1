package tv.vesper.app.movies

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.vesper.app.PlayerEngine

/** Builds the TV screens off a box and presses their buttons. No pictures: this machine cannot draw them. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [33], qualifiers = "w1280dp-h720dp-land-mdpi", application = Application::class)
class ScreensTest {
    @get:Rule(order = 0) val reg = object : TestWatcher() {
        override fun starting(d: Description) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
            coil.Coil.setImageLoader(coil.ImageLoader.Builder(app).dispatcher(kotlinx.coroutines.Dispatchers.Unconfined).build())
            Store.profiles.clear(); Store.profiles += Profile("p1", "Dad", false, "fn-popcorn-fg"); Store.profile = Store.profiles[0]
            Nav.tab("home"); Nav.editing = null; Nav.message = null; Party.leave()
        }
    }
    @get:Rule(order = 1) val rule = createComposeRule()
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private fun shot(name: String) { rule.waitForIdle() }
    private fun tap(tag: String) { runCatching { rule.onNodeWithTag(tag).performScrollTo() }; rule.onNodeWithTag(tag).performClick(); rule.waitForIdle() }

    @Test fun login() {
        rule.setContent { TvCanvas { LoginScreen() } }
        rule.onNodeWithTag("login-backdrop").assertExists(); rule.onNodeWithTag("login-qr-pane").assertExists(); rule.onNodeWithTag("login-use-remote").assertExists()
        shot("login")
    }

    @Test fun playbackChoicesAreKept() {
        rule.setContent { TvCanvas { SettingsScreen() } }
        shot("settings-playback")
        assertTrue(PlayerPrefs.autoNext(ctx))
        tap("settings-autonext-off"); assertFalse(PlayerPrefs.autoNext(ctx))
        tap("settings-autonext-on"); assertTrue(PlayerPrefs.autoNext(ctx))
        tap("settings-aspect-fill"); assertEquals("fill", PlayerPrefs.aspect(ctx))
        tap("settings-engine-vlc"); assertEquals(PlayerEngine.VLC, PlayerEngine.read(ctx))
        tap("settings-engine-exo_ffmpeg"); assertEquals(PlayerEngine.EXO_FFMPEG, PlayerEngine.read(ctx))
        shot("settings-playback-changed")
    }

    @Test fun pinAndProfile() {
        rule.setContent { TvCanvas { SettingsScreen() } }
        tap("settings-tab-profiles"); shot("settings-profiles")
        rule.onNodeWithTag("settings-pin-remove").assertDoesNotExist()
        tap("settings-pin"); shot("settings-pin-pad")
        listOf("4", "7", "1", "9").forEach { tap("pin-key-$it") }
        assertEquals("4719", Store.profile?.pin)
        rule.onNodeWithTag("settings-pin-remove").assertExists()
        tap("settings-pin-remove"); assertEquals("", Store.profile?.pin)
        tap("settings-signout"); rule.onNodeWithTag("settings-signout-confirm").assertExists(); shot("settings-signout")
        tap("settings-signout-cancel"); rule.onNodeWithTag("settings-switch-profile").assertExists()
        tap("settings-edit-profile"); assertEquals("p1", Nav.editing)
    }

    @Test fun backupScreens() {
        rule.setContent { TvCanvas { SettingsScreen() } }
        tap("settings-tab-backup"); shot("settings-backup")
        tap("backup-restore"); rule.onNodeWithTag("backup-code-input").performTextInput("ab12")
        tap("backup-code-next"); rule.onNodeWithTag("backup-error").assertExists(); shot("settings-backup-code")
        rule.onNodeWithTag("backup-code-input").performTextInput("cd"); tap("backup-code-next"); rule.onNodeWithTag("pin-pad").assertExists()
    }

    @Test fun backupKeepsAndRestoresProfiles() {
        val other = JSONObject().put("onnowtv-profiles-v1:someone_else", "[{\"id\":\"a\",\"name\":\"Ann\",\"pin\":\"1234\"},{\"id\":\"b\",\"name\":\"Bob\"}]").put("vesper-library:a", "{}").put("onnowtv-livecache-x", "big").put("unrelated", "x")
        assertEquals(2, Store.profilesIn(other))
        Store.restore(other)
        assertEquals(listOf("Ann", "Bob"), Store.profiles.map { it.name }); assertEquals("1234", Store.profiles[0].pin); assertNull(Store.profile)
        val out = Store.backupPayload()
        assertTrue(out.has("vesper-library:a")); assertFalse(out.has("onnowtv-livecache-x")); assertFalse(out.has("unrelated")); assertEquals(2, Store.profilesIn(out))
    }

    @Test fun homeRows() {
        val all = homeRowCatalog().map { it.first }
        Store.resetHomeRows()
        assertEquals(all, Store.arrange(all) { it })
        rule.setContent { TvCanvas { SettingsScreen() } }
        tap("settings-tab-rows"); shot("settings-rows")
        tap("rows-down-top10"); tap("rows-hide-networks")
        val (order, hidden) = Store.homeRowPrefs()
        assertEquals("top10", order[1]); assertEquals(all[1], order[0]); assertEquals(setOf("networks"), hidden)
        val shown = Store.arrange(all) { it }
        assertFalse("networks" in shown); assertEquals(all[1], shown[0]); assertEquals("top10", shown[1])
        shot("settings-rows-changed")
        tap("rows-reset"); assertEquals(all, Store.arrange(all) { it })
    }

    @Test fun watchTogether() {
        rule.setContent { TvCanvas { WatchTogetherScreen() } }
        rule.onNodeWithTag("party-host").assertExists(); shot("party-home")
        tap("party-join"); rule.onNodeWithTag("party-code-input").performTextInput("ab1"); tap("party-join-submit")
        rule.onNodeWithTag("party-note").assertExists(); shot("party-join")
        rule.runOnUiThread {
            Party.code = "K7P2QX"; Party.role = "host"; Party.memberId = "m1"; Party.live = true; Party.note = ""
            Party.members += PartyMember("m1", "Dad", "fn-popcorn-fg", true); Party.members += PartyMember("m2", "Kids room", "an-panda", false)
            Party.movie = JSONObject().put("title", "The Test Film").put("year", "2024").put("poster", "")
        }
        rule.waitForIdle()
        rule.onNodeWithTag("party-code").assertTextEquals("K7P2QX"); rule.onNodeWithTag("party-choose").assertExists(); rule.onNodeWithTag("party-pick-title").assertExists(); shot("party-lobby-host")
        rule.runOnUiThread { Party.role = "guest" }; rule.waitForIdle()
        rule.onNodeWithTag("party-choose").assertDoesNotExist(); rule.onNodeWithTag("party-leave").assertExists(); shot("party-lobby-guest")
        tap("party-leave"); rule.onNodeWithTag("party-host").assertExists()
    }

    @Test fun menuReachesBothAndFitsTheScreen() {
        rule.runOnUiThread { Nav.tab("settings") }
        rule.setContent { TvCanvas { App() } }
        rule.onNodeWithTag("settings-screen").assertExists()
        val logo = rule.onNodeWithTag("app-logo").getBoundsInRoot(); val first = rule.onNodeWithTag("movies-nav-home").getBoundsInRoot()
        val last = rule.onNodeWithTag("movies-nav-settings").getBoundsInRoot(); val me = rule.onNodeWithTag("account-button").getBoundsInRoot()
        assertTrue("menu starts after the logo: ${logo.right} / ${first.left}", first.left > logo.right)
        assertTrue("menu ends before the profile button: ${last.right} / ${me.left}", last.right < me.left)
        tap("movies-nav-party"); rule.onNodeWithTag("watch-together-screen").assertExists(); rule.onNodeWithTag("settings-screen").assertDoesNotExist()
        tap("account-button"); tap("account-settings"); rule.onNodeWithTag("settings-screen").assertExists()
        val pane = rule.onNodeWithTag("settings-playback").getBoundsInRoot(); val tab = rule.onNodeWithTag("settings-tab-rows").getBoundsInRoot()
        assertTrue("settings sit below the menu: ${tab.top}", rule.onNodeWithTag("settings-tab-playback").getBoundsInRoot().top.value > 96f)
        assertTrue("choices sit beside the list: ${tab.right} / ${pane.left}", pane.left > tab.right)
        assertTrue("last chip is on screen", rule.onNodeWithTag("settings-engine-exo").getBoundsInRoot().let { it.right.value < 1280f && it.bottom.value < 720f })
    }

    @Test fun recentSearchesCanBeDeleted() {
        rule.runOnUiThread { Store.recents.clear(); Store.addRecent("AVATAR"); Store.addRecent("home alone"); Store.addRecent("avatar"); Nav.tab("search") }
        org.junit.Assert.assertEquals(listOf("Avatar", "Home Alone"), Store.recents.toList())
        rule.setContent { TvCanvas { App() } }
        rule.onNodeWithTag("recent-searches").assertExists()
        rule.onNodeWithTag("recent-0").assertExists(); rule.onNodeWithTag("recent-1").assertExists()
        tap("recent-delete-0")
        org.junit.Assert.assertEquals(listOf("Home Alone"), Store.recents.toList())
        rule.onNodeWithTag("recent-1").assertDoesNotExist()
        tap("recent-clear")
        rule.onNodeWithTag("recent-searches").assertDoesNotExist()
        assertTrue(Store.recents.isEmpty())
    }

    @Test fun calendarFollowingAndTopTools() {
        val today = java.time.LocalDate.now()
        val eps = Calendar.parse(org.json.JSONArray("""[{"imdb_id":"tt0413573","name":"Grey's Anatomy","network":"ABC","poster_path":"/p.jpg","episodes":[{"season":23,"episode":8,"name":"Later","air_date":"${today.plusDays(1)}"},{"season":23,"episode":7,"name":"Sooner","air_date":"$today"}]}]"""), emptyMap())
        org.junit.Assert.assertEquals(listOf("S23E07", "S23E08"), eps.map { it.code })
        org.junit.Assert.assertEquals("Today", Calendar.dayLabel(eps[0].date)); org.junit.Assert.assertEquals("Tomorrow", Calendar.dayLabel(eps[1].date))
        rule.runOnUiThread { Store.following.clear(); Store.myList.clear(); Nav.tab("calendar") }
        rule.setContent { TvCanvas { App() } }
        rule.onNodeWithTag("calendar-empty").assertExists()
        rule.runOnUiThread { Store.toggleFollow(Title("tt0413573", "series", "Grey's Anatomy", "")) }
        rule.waitForIdle()
        rule.onNodeWithTag("calendar-empty").assertDoesNotExist()
        rule.runOnUiThread { Calendar.eps = eps }
        rule.waitForIdle()
        rule.onNodeWithTag("cal-month-grid").assertExists(); rule.onNodeWithTag("cal-day-$today").assertExists(); rule.onNodeWithTag("cal-detail-panel").assertExists()
        rule.onNodeWithTag("cal-episode-0").assertExists(); rule.onNodeWithTag("cal-rail-0").assertExists()
        org.junit.Assert.assertEquals(2, Calendar.week().size)
        val shown = java.time.YearMonth.now()
        tap("cal-next-month"); rule.onNodeWithTag("cal-day-${shown.plusMonths(1).atDay(1)}").assertExists(); tap("cal-prev-month")
        rule.runOnUiThread { Nav.tab("home") }
        rule.waitForIdle()
        rule.runOnUiThread { Nav.tab("calendar") }
        rule.waitForIdle()
        assertTrue(Store.isFollowing("tt0413573"))
        val last = rule.onNodeWithTag("movies-nav-settings").getBoundsInRoot(); val tool = rule.onNodeWithTag("top-autoplay").getBoundsInRoot(); val me = rule.onNodeWithTag("account-button").getBoundsInRoot()
        assertTrue("tools sit between the menu and the profile button: ${last.right} / ${tool.left} / ${me.left}", tool.left > last.right && rule.onNodeWithTag("top-boost").getBoundsInRoot().right < me.left)
        val was = Store.autoplay
        tap("top-autoplay"); assertTrue(Store.autoplay != was); tap("top-autoplay"); assertTrue(Store.autoplay == was)
        tap("top-speedtest"); rule.onNodeWithTag("speed-test").assertExists()
        tap("speed-test-close"); rule.onNodeWithTag("speed-test").assertDoesNotExist()
        rule.runOnUiThread { Store.toggleFollow(Title("tt0413573", "series", "Grey's Anatomy", "")); Calendar.due = eps.take(1) }
        rule.waitForIdle()
        rule.onNodeWithTag("new-episodes").assertExists(); tap("new-episodes-close"); rule.onNodeWithTag("new-episodes").assertDoesNotExist()
    }

    @Test fun ownHomeRowsCanBeMadeAndRemoved() {
        rule.runOnUiThread { Store.customRows().forEach { Store.removeCustomRow(it.id) } }
        val row = Store.addCustomRow("  zombie   movies ")
        org.junit.Assert.assertEquals("custom:zombie-movies", row?.id); org.junit.Assert.assertEquals("Zombie Movies", row?.label); org.junit.Assert.assertEquals("zombie movies", row?.query)
        org.junit.Assert.assertNull(Store.addCustomRow("Zombie Movies"))
        assertTrue(homeRowCatalog().any { it.first == "custom:zombie-movies" && it.second == "Zombie Movies" })
        Store.resetHomeRows()
        org.junit.Assert.assertEquals(1, Store.customRows().size)
        Store.removeCustomRow("custom:zombie-movies")
        assertTrue(Store.customRows().isEmpty() && homeRowCatalog().none { it.first.startsWith("custom:") })
    }

    @Test fun manageProfilesKeepsPicturesInPlace() {
        rule.setContent { TvCanvas { ProfilesScreen() } }
        val before = rule.onNodeWithTag("profile-0").getBoundsInRoot()
        tap("manage-profiles")
        val after = rule.onNodeWithTag("profile-0").getBoundsInRoot()
        assertTrue("picture moved or stretched: $before -> $after", (after.right - after.left) == (before.right - before.left) && after.left.value > 300f && after.right.value < 980f && after.top == before.top)
        rule.onNodeWithTag("profiles-title").assertExists()
    }

    @Test fun moviesHasCinemaChristmasAndHallmark() {
        rule.runOnUiThread { Nav.tab("movies") }
        rule.setContent { TvCanvas { App() } }
        listOf("special-in-cinema", "special-christmas", "special-hallmark").forEach { rule.onNodeWithTag(it).assertExists() }
        rule.runOnUiThread { Nav.tab("series") }
        rule.waitForIdle()
        rule.onNodeWithTag("special-hallmark").assertDoesNotExist()
    }

    @Test fun signInCardSwitchesBetweenPhoneAndRemote() {
        rule.setContent { TvCanvas { TvLoginCard("https://onnowhub.com/signin.html?c=x", "waiting") } }
        rule.onNodeWithTag("phone-qr-code").assertExists(); rule.onNodeWithTag("login-qr-status").assertExists()
        tap("login-use-remote"); rule.onNodeWithTag("login-username").assertExists(); rule.onNodeWithTag("login-qr-pane").assertDoesNotExist()
        tap("login-submit"); rule.onNodeWithTag("login-error").assertExists()
        tap("login-use-phone"); rule.onNodeWithTag("login-qr-pane").assertExists()
    }
}
