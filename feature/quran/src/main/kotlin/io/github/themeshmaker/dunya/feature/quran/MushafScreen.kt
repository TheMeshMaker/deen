/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.feature.quran

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.themeshmaker.dunya.core.designsystem.component.DeenScaffold
import io.github.themeshmaker.dunya.core.designsystem.icon.DeenIcons
import io.github.themeshmaker.dunya.core.designsystem.theme.DeenTextStyles
import io.github.themeshmaker.dunya.core.designsystem.theme.DeenTheme
import io.github.themeshmaker.dunya.core.model.Ayah
import io.github.themeshmaker.dunya.core.model.QuranPosition
import io.github.themeshmaker.dunya.core.model.Reciter
import io.github.themeshmaker.dunya.core.ui.R as UiR
import io.github.themeshmaker.dunya.core.ui.isArabicUi
import io.github.themeshmaker.dunya.core.ui.localDigits
import kotlin.math.sqrt
import kotlinx.coroutines.launch

/** The Quran page by page: swipe like turning the pages of the mushaf, press and hold a verse for its options. */
@Composable
internal fun MushafScreenRoute(
    onBack: () -> Unit,
    onVerseView: (surah: Int, ayah: Int) -> Unit,
    onOpenTafsir: (surah: Int, ayah: Int) -> Unit,
    viewModel: MushafViewModel = hiltViewModel()
) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value ?: return
    val audio by viewModel.audioState.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = state.pages.pageOf(state.start) - 1) { state.pages.count }
    val page = pager.settledPage + 1
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val arabicUi = isArabicUi
    val reciter = Reciter.byId(state.reading.reciterId)
    var choosingPage by rememberSaveable { mutableStateOf(false) }
    var choosingReciter by rememberSaveable { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<QuranPosition?>(null) }

    LaunchedEffect(page) { viewModel.onPage(page) }
    // The recitation turns the page when it reaches the next one, unless the reader is elsewhere.
    val reciting = audio.surah?.let { surah -> audio.ayah?.let { QuranPosition(surah, it.coerceAtLeast(1)) } }
    LaunchedEffect(reciting) {
        if (reciting != null && state.pages.pageOf(reciting) == pager.currentPage + 2) pager.animateScrollToPage(pager.currentPage + 1)
    }

    // The verse the reader came for, or the first on the page.
    val here = state.start.takeIf { state.pages.pageOf(it) == page } ?: state.pages.start(page)
    DeenScaffold(
        title = surahTitle(state.surahs[here.surah - 1]),
        onBack = onBack,
        backLabel = stringResource(UiR.string.core_ui_back),
        largeTitle = false,
        actions = {
            IconButton(onClick = { onVerseView(here.surah, here.ayah) }) {
                Icon(painterResource(DeenIcons.List), contentDescription = stringResource(R.string.feature_quran_verse_view))
            }
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (audio.active) {
                    PlayerBar(
                        audio = audio,
                        reciterName = reciter.name(arabicUi),
                        onPlay = viewModel::togglePlay,
                        onNext = viewModel::next,
                        onPrevious = viewModel::previous,
                        onReciter = { choosingReciter = true },
                        onClose = viewModel::stop
                    )
                }
                PageFooter(page, state.juzOf(page), if (audio.active) Modifier else Modifier.navigationBarsPadding()) {
                    choosingPage = true
                }
            }
        }
    ) { padding ->
        // Pages turn right to left, whatever the language of the app.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                beyondViewportPageCount = 1
            ) { index ->
                val parts by produceState(emptyList<MushafPart>(), index) { value = viewModel.page(state.pages, index + 1) }
                if (parts.isNotEmpty()) {
                    MushafPage(
                        parts = parts,
                        scale = state.reading.arabicScale,
                        bookmarks = state.bookmarks,
                        marked = chosen ?: reciting?.takeIf { audio.ayah != 0 },
                        onVerse = { chosen = it }
                    )
                }
            }
        }
    }

    chosen?.let { position ->
        val surah = state.surahs[position.surah - 1]
        val ayah by produceState<Ayah?>(null, position) {
            value = viewModel.page(state.pages, state.pages.pageOf(position)).flatMap { it.ayahs }
                .firstOrNull { it.surah == position.surah && it.number == position.ayah }
        }
        ayah?.let { verse ->
            fun close(action: () -> Unit): () -> Unit = {
                action()
                chosen = null
            }
            AyahActionsSheet(
                surah = surah,
                ayah = verse,
                bookmarked = position in state.bookmarks,
                onDismiss = { chosen = null },
                onPlay = close { viewModel.play(surah, verse.number, reciter, arabicUi) },
                onTafsir = close { onOpenTafsir(surah.number, verse.number) },
                onBookmark = close { viewModel.toggleBookmark(position) },
                onCopy = close { context.copy(verse.text, surah, verse.number) },
                onShare = close { context.shareAyah(verse.text, surah, verse.number) }
            )
        }
    }
    if (choosingPage) {
        GoToPageDialog(state.pages.count, onGo = { scope.launch { pager.scrollToPage(it - 1) } }, onDismiss = { choosingPage = false })
    }
    if (choosingReciter) {
        ReciterDialog(selected = reciter, onSelect = {
            viewModel.setReciter(it)
            // Switching voice carries on from the same verse.
            if (reciting != null && audio.playing) viewModel.play(state.surahs[reciting.surah - 1], reciting.ayah, it, arabicUi)
            choosingReciter = false
        }, onDismiss = { choosingReciter = false })
    }
}

/** One page: its verses run on like in the mushaf, sized to fill the screen (or larger, and scrolling, if the reader asked). */
@Composable
internal fun MushafPage(
    parts: List<MushafPart>,
    scale: Float,
    bookmarks: Set<QuranPosition>,
    marked: QuranPosition?,
    onVerse: (QuranPosition) -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val green = DeenTheme.recitation
    val page = remember(parts, primary) { pageText(parts, primary) }
    val text = remember(page, bookmarks, marked) {
        AnnotatedString.Builder(page.text).apply {
            page.verses.forEach { (position, range) ->
                if (position in
                    bookmarks
                ) {
                    addStyle(SpanStyle(background = primary.copy(alpha = 0.16f)), page.markStart(range), range.last + 1)
                }
                if (position == marked) addStyle(SpanStyle(background = green.copy(alpha = 0.14f)), range.first, range.last + 1)
            }
        }.toAnnotatedString()
    }
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer(cacheSize = 2)
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.TopCenter) {
        val width = minOf(maxWidth, PAGE_WIDTH)
        val pageHeight = maxHeight
        val fit = with(LocalDensity.current) {
            val w = width.roundToPx()
            val h = pageHeight.roundToPx()
            remember(page, w, h, density, fontScale) { fitSize(measurer, page.text, w, h) }
        }
        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(Modifier.heightIn(min = pageHeight).widthIn(max = PAGE_WIDTH), contentAlignment = Alignment.Center) {
                Text(
                    text,
                    style = MushafStyle.copy(fontSize = (fit * scale).sp),
                    onTextLayout = { layout = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind { layout?.let { result -> page.headers.forEach { drawHeader(result, it, primary) } } }
                        .pointerInput(page) {
                            detectTapGestures(onLongPress = { at ->
                                val offset = layout?.getOffsetForPosition(at) ?: return@detectTapGestures
                                val verse = page.verses.firstOrNull { offset in it.second } ?: return@detectTapGestures
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onVerse(verse.first)
                            })
                        }
                )
            }
        }
    }
}

/** A page's text with where each verse and each surah heading sits in it. */
internal class PageText(val text: AnnotatedString, val verses: List<Pair<QuranPosition, IntRange>>, val headers: List<IntRange>) {
    /** Where the end-of-verse ornament of the verse at [range] starts. */
    fun markStart(range: IntRange): Int = text.text.lastIndexOf('\u06DD', range.last)
}

internal fun pageText(parts: List<MushafPart>, accent: Color): PageText {
    val verses = mutableListOf<Pair<QuranPosition, IntRange>>()
    val headers = mutableListOf<IntRange>()
    val text = buildAnnotatedString {
        parts.forEach { part ->
            val first = part.ayahs.first()
            if (first.number == 1) {
                withStyle(ParagraphStyle(textAlign = TextAlign.Center)) {
                    val from = length
                    withStyle(SpanStyle(color = accent)) { append("سُورَةُ ${part.surah.arabicName}") }
                    headers += from until length
                }
                first.bismillah?.let { withStyle(ParagraphStyle(textAlign = TextAlign.Center)) { append(it) } }
            }
            withStyle(ParagraphStyle(textAlign = TextAlign.Justify)) {
                part.ayahs.forEachIndexed { i, ayah ->
                    if (i > 0) append(' ')
                    val from = length
                    append(ayah.text)
                    append('\u00A0')
                    withStyle(SpanStyle(color = accent)) { append(endOfAyah(ayah.number)) }
                    verses += QuranPosition(ayah.surah, ayah.number) to (from until length)
                }
            }
        }
    }
    return PageText(text, verses, headers)
}

private val PAGE_WIDTH = 620.dp
private const val LARGEST = 30f
private const val SMALLEST = 15f

// Tall lines: the font sets the pause marks high above the words, where the line above would touch them.
private val MushafStyle: TextStyle = DeenTextStyles.quran.copy(lineHeight = 2.25.em, textDirection = TextDirection.Rtl)

/** The largest text size (sp) at which the whole page fits [width] × [height] pixels, within readable bounds. */
private fun fitSize(measurer: TextMeasurer, text: AnnotatedString, width: Int, height: Int): Float {
    var size = LARGEST
    while (size > SMALLEST) {
        val needed = measurer.measure(text, MushafStyle.copy(fontSize = size.sp), constraints = Constraints(maxWidth = width)).size.height
        if (needed <= height) return size
        // The area text covers grows with the square of its size: jump close, then settle.
        size = maxOf(SMALLEST, minOf(size - 0.25f, size * sqrt(height.toFloat() / needed)))
    }
    return SMALLEST
}

/** The band behind a surah's name. */
private fun DrawScope.drawHeader(layout: TextLayoutResult, range: IntRange, color: Color) {
    if (range.last >= layout.layoutInput.text.length) return
    val line = layout.getLineForOffset(range.first)
    val inset = 4.dp.toPx()
    val top = Offset(1f, layout.getLineTop(line) + inset)
    val size = Size(this.size.width - 2f, layout.getLineBottom(line) - layout.getLineTop(line) - 2 * inset)
    val corner = CornerRadius(14.dp.toPx())
    drawRoundRect(color.copy(alpha = 0.08f), top, size, corner)
    drawRoundRect(color.copy(alpha = 0.35f), top, size, corner, style = Stroke(1.dp.toPx()))
}

/** "Page 42 · Juz 3"; tapping it goes to another page. */
@Composable
internal fun PageFooter(page: Int, juz: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .padding(bottom = 4.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.feature_quran_go_to_page), onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            stringResource(R.string.feature_quran_page, localDigits(page)),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            "· " + stringResource(R.string.feature_quran_juz, localDigits(juz)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GoToPageDialog(count: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var entry by rememberSaveable { mutableStateOf("") }
    val page = entry.toIntOrNull()?.takeIf { it in 1..count }
    fun go() {
        page?.let(onGo) ?: return
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feature_quran_go_to_page)) },
        text = {
            OutlinedTextField(
                value = entry,
                onValueChange = { typed -> entry = typed.filter { it.isDigit() }.take(3) },
                placeholder = { Text("${localDigits(1)} – ${localDigits(count)}") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() })
            )
        },
        confirmButton = { TextButton(onClick = { go() }, enabled = page != null) { Text(stringResource(R.string.feature_quran_go)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } }
    )
}
