/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.feature.quran

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.themeshmaker.dunya.core.audio.QuranAudioController
import io.github.themeshmaker.dunya.core.audio.QuranAudioState
import io.github.themeshmaker.dunya.core.domain.ActivityRepository
import io.github.themeshmaker.dunya.core.domain.ContentRepository
import io.github.themeshmaker.dunya.core.domain.QuranPages
import io.github.themeshmaker.dunya.core.domain.UserDataRepository
import io.github.themeshmaker.dunya.core.model.Ayah
import io.github.themeshmaker.dunya.core.model.JuzStart
import io.github.themeshmaker.dunya.core.model.QuranPosition
import io.github.themeshmaker.dunya.core.model.ReadingSettings
import io.github.themeshmaker.dunya.core.model.Reciter
import io.github.themeshmaker.dunya.core.model.Surah
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The verses of one surah that are on a page. */
data class MushafPart(val surah: Surah, val ayahs: List<Ayah>)

data class MushafUiState(
    val pages: QuranPages,
    val surahs: List<Surah>,
    val juz: List<JuzStart>,
    val start: QuranPosition,
    val bookmarks: Set<QuranPosition> = emptySet(),
    val reading: ReadingSettings = ReadingSettings()
) {
    /** The juz [page] is in: the last one that has started by the page's first verse. */
    fun juzOf(page: Int): Int = juz.last { pages.pageOf(QuranPosition(it.surah, it.ayah)) <= page }.juz
}

/** The surahs, or parts of them, on [page]. */
internal suspend fun mushafParts(content: ContentRepository, pages: QuranPages, page: Int): List<MushafPart> {
    val surahs = content.surahs()
    val last = if (page < pages.count) pages.start(page + 1).surah else surahs.size
    return (pages.start(page).surah..last).mapNotNull { surah ->
        val ayahs = content.ayahs(surah).filter { pages.pageOf(QuranPosition(surah, it.number)) == page }
        if (ayahs.isEmpty()) null else MushafPart(surahs[surah - 1], ayahs)
    }
}

/** The Quran page by page, divided exactly like the 604 pages of the Madani mushaf. */
@OptIn(FlowPreview::class)
@HiltViewModel
class MushafViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val content: ContentRepository,
    private val activity: ActivityRepository,
    private val userData: UserDataRepository,
    private val audio: QuranAudioController
) : ViewModel() {
    private val start = savedStateHandle.toRoute<QuranReaderRoute>().let { QuranPosition(it.surah, it.ayah.coerceAtLeast(1)) }
    private val loaded = MutableStateFlow<MushafUiState?>(null)
    private val shownPage = MutableStateFlow<Int?>(null)

    val uiState: StateFlow<MushafUiState?> = combine(
        loaded.filterNotNull(),
        activity.activity,
        userData.userData
    ) { state, a, data -> state.copy(bookmarks = a.bookmarks.toSet(), reading = data.reading) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val audioState: StateFlow<QuranAudioState> = audio.state.map { it.copy(positionMs = 0) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), audio.state.value)

    init {
        viewModelScope.launch {
            val pages = QuranPages(content.pageStarts())
            loaded.value = MushafUiState(pages, content.surahs(), content.juzStarts(), start)
            val place = ReadingPlace(activity, pages)
            shownPage.filterNotNull().debounce(SAVE_DELAY_MS).collect { page ->
                place.save(
                    when (page) {
                        pages.count -> END_OF_QURAN
                        pages.pageOf(start) -> start
                        else -> pages.start(page)
                    }
                )
            }
        }
    }

    suspend fun page(pages: QuranPages, page: Int): List<MushafPart> = mushafParts(content, pages, page)

    fun onPage(page: Int) {
        shownPage.value = page
    }

    fun toggleBookmark(position: QuranPosition) {
        viewModelScope.launch { activity.toggleBookmark(position) }
    }

    fun play(surah: Surah, ayah: Int, reciter: Reciter, arabicUi: Boolean) =
        audio.play(surah.number, ayah, surah.ayahCount, reciter, surah.arabicName, reciter.name(arabicUi))

    fun togglePlay() = audio.toggle()

    fun next() = audio.next()

    fun previous() = audio.previous()

    fun stop() = audio.stop()

    fun setReciter(reciter: Reciter) {
        viewModelScope.launch { userData.setReadingSettings(userData.userData.first().reading.copy(reciterId = reciter.id)) }
    }

    private companion object {
        const val SAVE_DELAY_MS = 600L
        val END_OF_QURAN = QuranPosition(114, 6)
    }
}
