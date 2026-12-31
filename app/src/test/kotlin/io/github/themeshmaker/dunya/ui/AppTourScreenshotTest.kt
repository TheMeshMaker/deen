/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.ui

import android.provider.Settings
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.themeshmaker.dunya.DeenApplication
import io.github.themeshmaker.dunya.MainActivity
import io.github.themeshmaker.dunya.R
import io.github.themeshmaker.dunya.core.domain.UserDataRepository
import io.github.themeshmaker.dunya.core.model.CalculationMethod
import io.github.themeshmaker.dunya.core.model.Coordinates
import io.github.themeshmaker.dunya.core.model.LocationSource
import io.github.themeshmaker.dunya.core.model.PrayerSettings
import io.github.themeshmaker.dunya.core.model.SavedLocation
import io.github.themeshmaker.dunya.core.model.ThemeMode
import io.github.themeshmaker.dunya.core.model.ThemeStyle
import io.github.themeshmaker.dunya.core.model.UiStyle
import io.github.themeshmaker.dunya.feature.more.R as MoreR
import io.github.themeshmaker.dunya.feature.settings.R as SettingsR
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Starts the real app, opens every screen and photographs it (build/outputs/roborazzi/tour-…). Only runs with
 * -Pscreenshots: `./gradlew :app:testFossDebugUnitTest -Pscreenshots --tests "*AppTour*"`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AppTourScreenshotTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication() as DeenApplication

    @Before
    fun noAnimations() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun settle(times: Int = 3) = repeat(times) {
        compose.waitForIdle()
        Thread.sleep(250)
        compose.waitForIdle()
    }

    private fun tour(name: String, style: UiStyle, theme: ThemeStyle, mode: ThemeMode) {
        val userData = app.alarmSync.javaClass.declaredFields.first { it.type == UserDataRepository::class.java }
            .apply { isAccessible = true }.get(app.alarmSync) as UserDataRepository
        runBlocking {
            userData.setLocation(
                SavedLocation("Riyadh", "الرياض", "SA", Coordinates(24.7136, 46.6753), ZoneId.of("Asia/Riyadh"), LocationSource.MANUAL)
            )
            userData.setPrayerSettings(PrayerSettings(CalculationMethod.UMM_AL_QURA))
            userData.setUiStyle(style)
            userData.setThemeStyle(theme)
            userData.setThemeMode(mode)
            userData.setOnboardingComplete()
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun shoot(screen: String) {
                settle()
                compose.onRoot().captureRoboImage("build/outputs/roborazzi/tour-$name-$screen.png")
            }

            fun back() {
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                settle()
            }

            fun tab(label: Int) {
                // Sleek and Glass show the label of the chosen tab only; the others are named icons.
                val name = app.getString(label)
                compose.onAllNodes(hasText(name) or hasContentDescription(name)).onLast().performClick()
                settle()
            }

            /** Opens the row with this text from the list on screen, photographs it and returns. */
            fun visit(label: Int, screen: String, inside: () -> Unit = {}) {
                val text = app.getString(label)
                val scrollables = compose.onAllNodes(hasScrollToNodeAction())
                if (scrollables.fetchSemanticsNodes().isNotEmpty()) scrollables.onFirst().performScrollToNode(hasText(text))
                val row = compose.onAllNodesWithText(text).onFirst()
                runCatching { row.performScrollTo() }
                row.performClick()
                shoot(screen)
                inside()
                back()
            }
            shoot("1-today")
            tab(R.string.nav_quran)
            shoot("2-quran")
            tab(R.string.nav_hadith)
            shoot("3-hadith")
            tab(R.string.nav_adhkar)
            shoot("4-adhkar")
            tab(R.string.nav_more)
            shoot("5-more")
            visit(MoreR.string.feature_more_qibla, "6-qibla")
            visit(MoreR.string.feature_more_timetable, "7-timetable")
            visit(MoreR.string.feature_more_calendar, "7-calendar")
            visit(MoreR.string.feature_more_tasbih, "8-tasbih")
            visit(MoreR.string.feature_more_tracker, "8-tracker")
            visit(MoreR.string.feature_more_reliability, "9-reliability")
            visit(MoreR.string.feature_more_sources, "9-sources")
            visit(MoreR.string.feature_more_settings, "a-settings") {
                visit(SettingsR.string.feature_settings_voice, "b-voice")
                visit(SettingsR.string.feature_settings_method, "b-method")
                visit(SettingsR.string.feature_settings_location, "b-location")
            }
        }
    }

    @Test fun sleek() = tour("sleek", UiStyle.SLEEK, ThemeStyle.EMERALD, ThemeMode.LIGHT)

    @Test fun classicDark() = tour("classic-dark", UiStyle.CLASSIC, ThemeStyle.ANDALUS, ThemeMode.DARK)

    @Test
    @Config(qualifiers = "ar-ldrtl-w412dp-h915dp-xhdpi")
    fun liquidArabic() = tour("liquid-ar", UiStyle.LIQUID, ThemeStyle.EMERALD, ThemeMode.LIGHT)

    @Test
    @Config(qualifiers = "ar-ldrtl-w412dp-h915dp-xhdpi")
    fun heritageArabic() = tour("heritage-ar", UiStyle.HERITAGE, ThemeStyle.DESERT, ThemeMode.LIGHT)

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun glassSmall() = tour("glass-small", UiStyle.GLASS, ThemeStyle.KISWAH, ThemeMode.DARK)
}
