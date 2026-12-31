/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.feature.quran

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.themeshmaker.dunya.core.designsystem.component.DeenScaffold
import io.github.themeshmaker.dunya.core.designsystem.component.LiquidBackdrop
import io.github.themeshmaker.dunya.core.designsystem.component.ProvideLiquidGlass
import io.github.themeshmaker.dunya.core.designsystem.component.liquidSource
import io.github.themeshmaker.dunya.core.designsystem.component.pageBackground
import io.github.themeshmaker.dunya.core.designsystem.theme.DeenTheme
import io.github.themeshmaker.dunya.core.domain.ContentRepository
import io.github.themeshmaker.dunya.core.domain.QuranPages
import io.github.themeshmaker.dunya.core.model.QuranPosition
import io.github.themeshmaker.dunya.core.model.ThemeMode
import io.github.themeshmaker.dunya.core.model.ThemeStyle
import io.github.themeshmaker.dunya.core.model.UiStyle
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Quran tab and the page view with the real text, as PNGs in build/outputs/roborazzi. Only runs with -Pscreenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class QuranScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    /** The app's own content; the class is internal to :core:content. */
    private val content = Class.forName("io.github.themeshmaker.dunya.core.content.AssetContentRepository")
        .getConstructor(Context::class.java).newInstance(RuntimeEnvironment.getApplication()) as ContentRepository

    @Before
    fun noAnimations() {
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun shoot(name: String, style: UiStyle, theme: ThemeStyle, dark: Boolean, screen: @Composable () -> Unit) {
        compose.setContent {
            DeenTheme(style = theme, themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT, uiStyle = style) {
                if (style == UiStyle.LIQUID) {
                    ProvideLiquidGlass(dark) {
                        LiquidBackdrop(vivid = false, modifier = Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().liquidSource(1f)) { screen() }
                    }
                } else {
                    Box(Modifier.fillMaxSize().pageBackground(DeenTheme.look)) { screen() }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/quran-$name.png")
    }

    private fun page(
        number: Int,
        style: UiStyle = UiStyle.SLEEK,
        theme: ThemeStyle = ThemeStyle.EMERALD,
        dark: Boolean = false,
        bookmarked: QuranPosition? = null,
        marked: QuranPosition? = null
    ) {
        val surahs = runBlocking { content.surahs() }
        val pages = QuranPages(runBlocking { content.pageStarts() })
        val parts = runBlocking { mushafParts(content, pages, number) }
        shoot("page-$number-${style.name.lowercase()}${if (dark) "-dark" else ""}", style, theme, dark) {
            DeenScaffold(
                title = surahTitle(surahs[pages.start(number).surah - 1]),
                onBack = {},
                backLabel = "",
                largeTitle = false,
                bottomBar = {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { PageFooter(number, 1) {} }
                }
            ) { padding ->
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        MushafPage(parts, 1f, setOfNotNull(bookmarked), marked) {}
                    }
                }
            }
        }
    }

    @Test fun opening() = page(1)

    @Test fun baqarah() = page(42, bookmarked = QuranPosition(2, 255), marked = QuranPosition(2, 254))

    @Test
    @Config(qualifiers = "ar-ldrtl-w412dp-h915dp-xxhdpi")
    fun longPageDark() = page(145, UiStyle.LIQUID, ThemeStyle.KISWAH, dark = true)

    @Test fun lastPage() = page(604, UiStyle.CLASSIC)

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun smallPhone() = page(270, UiStyle.HERITAGE)

    private fun home(name: String, query: String, style: UiStyle, theme: ThemeStyle = ThemeStyle.EMERALD, dark: Boolean = false) {
        val state = runBlocking {
            QuranHomeUiState(
                surahs = content.surahs(),
                juz = content.juzStarts(),
                lastRead = QuranPosition(18, 10),
                query = query,
                pages = QuranPages(content.pageStarts()),
                today = LocalDate.of(2026, 10, 14),
                matches = if (query.isEmpty()) emptyList() else content.searchQuran(query, 100)
            )
        }
        shoot("home-$name", style, theme, dark) {
            QuranHomeScreen(state, { _, _ -> }, {}, {}, {}, KhatmahActions({ _, _ -> }, {}))
        }
    }

    @Test fun homeSleek() = home("sleek", "", UiStyle.SLEEK)

    @Test
    @Config(qualifiers = "ar-ldrtl-w412dp-h915dp-xxhdpi")
    fun searchArabic() = home("search-ar", "الصلاة", UiStyle.LIQUID, ThemeStyle.KISWAH, dark = true)

    @Test fun searchEnglish() = home("search-en", "mercy", UiStyle.CLASSIC)
}
