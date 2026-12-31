package dev.mox.eq

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import dev.mox.eq.core.*
import dev.mox.eq.features.Nav
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Starts the real application and activity on the JVM, then composes, lays out and draws every screen in every
 * built-in theme. It fails on any crash and writes screenshots to app/build/shots for visual review.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-420dpi")
class UiSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) { rule.waitForIdle(); rule.onRoot().captureRoboImage("build/shots/$name.png") }

    @Test fun everyScreenInEveryTheme() {
        rule.runOnUiThread {
            AudioState.applyPreset(PresetStore.find("builtin:mox-spatial")!!)
            AudioState.addFilter(); AudioState.setFilter(0, Filter(FilterType.HIGH_SHELF, 8000f, 3f, .8f))
        }
        for (t in Themes.builtins) {
            rule.runOnUiThread { Themes.select(t.id) }
            for (tab in Nav.sections.indices) {
                rule.runOnUiThread { Nav.go(tab) }
                shot("${t.id}-$tab-${Nav.sections[tab].lowercase().replace(' ', '-')}")
            }
            for (e in 1..3) { rule.runOnUiThread { Nav.go(1); Nav.eqTab = e }; shot("${t.id}-1-equalizer-tab$e") }
            rule.runOnUiThread { Nav.eqTab = 0; AudioState.setBandCount(31) }; shot("${t.id}-1-equalizer-31")
            rule.runOnUiThread { AudioState.setBandCount(10); Nav.go(6, "theme") }; shot("${t.id}-theme-studio")
        }
        rule.runOnUiThread { Themes.select("graphite") }
        for (p in listOf("Audio", "What runs where", "Double sound fix", "Appearance", "Visualization", "Background and notifications", "Privacy", "Accessibility", "Vibration", "About")) {
            rule.runOnUiThread { Nav.go(6, p) }; shot("settings-${p.lowercase().replace(' ', '-')}")
        }
        rule.runOnUiThread { Prefs.themeMode = 1; Themes.select("swiss"); Nav.go(0) }; shot("swiss-dark-home")
        rule.runOnUiThread { Prefs.themeMode = 0; Themes.select("glass"); Nav.go(1) }; shot("glass-light-equalizer")
        rule.runOnUiThread { Prefs.themeMode = -1; Themes.resolve() }
        assertEquals(BuildConfig.APPLICATION_ID, rule.activity.packageName)
    }
}
