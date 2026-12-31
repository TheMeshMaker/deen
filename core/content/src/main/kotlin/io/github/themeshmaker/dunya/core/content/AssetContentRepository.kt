/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.core.content

import android.content.Context
import android.content.res.AssetManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.themeshmaker.dunya.core.domain.ContentRepository
import io.github.themeshmaker.dunya.core.model.AdhkarCategory
import io.github.themeshmaker.dunya.core.model.Ayah
import io.github.themeshmaker.dunya.core.model.Hadith
import io.github.themeshmaker.dunya.core.model.HadithCollection
import io.github.themeshmaker.dunya.core.model.HadithEntry
import io.github.themeshmaker.dunya.core.model.JuzStart
import io.github.themeshmaker.dunya.core.model.ProphetFact
import io.github.themeshmaker.dunya.core.model.QuranPosition
import io.github.themeshmaker.dunya.core.model.Surah
import io.github.themeshmaker.dunya.core.model.TafsirEntry
import io.github.themeshmaker.dunya.core.model.TafsirSource
import io.github.themeshmaker.dunya.core.model.VerseMatch
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reads the bundled texts from assets on first use and keeps the small ones in memory. Hadith
 * collections are one file per book, so only the book being read is loaded.
 */
@Singleton
internal class AssetContentRepository @Inject constructor(@ApplicationContext context: Context) : ContentRepository {
    private val assets: AssetManager = context.assets

    /** A text read on first use and kept. Each has its own lock, so a big one never holds up the others. */
    private class Kept<T : Any>(private val load: suspend () -> T) {
        private val mutex = Mutex()

        @Volatile private var value: T? = null

        suspend fun get(): T = value ?: mutex.withLock { value ?: withContext(Dispatchers.IO) { load() }.also { value = it } }
    }

    private val quran = Kept { verses("quran/quran-uthmani.txt") { parseQuranText(it) } }

    /** Every verse with its [ArabicText.skeleton], for searching. */
    private val searchable = Kept { quran.get().toSortedMap().values.flatten().map { it to ArabicText.skeleton(it.text) } }
    private val quranMeta = Kept { parseQuranMeta(read("quran/quran-meta.json")) }
    private val adhkar = Kept { parseAdhkar(read("adhkar.json")) }
    private val nawawi = Kept { parseNawawi(read("hadith/nawawi40.json")) }
    private val facts = Kept { parseFacts(read("prophet-facts.json")) }
    private val hadithIndex = Kept { parseHadithIndex(read("hadith/collections.json")) }
    private val jalalayn = Kept { verses("tafsir/jalalayn.tsv") { parseVerseTsv(it) } }
    private val pickthall = Kept { verses("quran/pickthall.tsv") { parseVerseTsv(it) } }

    private val tafsirStore = TafsirStore(context)

    /** The last book opened, so paging back and forth in a reader doesn't re-read it. */
    @Volatile private var lastBook: Pair<String, List<HadithEntry>>? = null

    override suspend fun adhkar(): List<AdhkarCategory> = adhkar.get()

    override suspend fun surahs(): List<Surah> = meta().surahs

    override suspend fun juzStarts(): List<JuzStart> = meta().juz

    override suspend fun pageStarts(): List<QuranPosition> = meta().pages

    override suspend fun ayahs(surah: Int): List<Ayah> = quran.get()[surah].orEmpty()

    override suspend fun searchQuran(query: String, limit: Int): List<VerseMatch> {
        val arabic = query.any { it in '\u0600'..'\u06FF' }
        val needle = if (arabic) ArabicText.skeleton(query) else query.trim().lowercase()
        if (needle.length < 2) return emptyList()
        val verses = searchable.get()
        val meanings = if (arabic) emptyMap() else pickthall.get()
        return withContext(Dispatchers.Default) {
            verses.asSequence().mapNotNull { (ayah, skeleton) ->
                ensureActive()
                val meaning = meanings[ayah.surah]?.get(ayah.number)
                val hit = if (arabic) needle in skeleton else meaning != null && needle in meaning.lowercase()
                if (hit) VerseMatch(QuranPosition(ayah.surah, ayah.number), ayah.text, meaning) else null
            }.take(limit).toList()
        }
    }

    override suspend fun nawawi(): List<Hadith> = nawawi.get()

    override suspend fun prophetFacts(): List<ProphetFact> = facts.get()

    override suspend fun hadithCollections(): List<HadithCollection> = index().collections

    override suspend fun hadithBook(collectionId: String, book: Int): List<HadithEntry> {
        val key = "$collectionId/$book"
        lastBook?.takeIf { it.first == key }?.let { return it.second }
        val index = index()
        val entries = withContext(Dispatchers.IO) {
            lines("hadith/$collectionId/$book.tsv").mapNotNull { parseHadithLine(it, collectionId, book, index) }.toList()
        }
        lastBook = key to entries
        return entries
    }

    override suspend fun searchHadith(collectionId: String, query: String, limit: Int): List<HadithEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val index = index()
        val collection = index.collections.firstOrNull { it.id == collectionId } ?: return emptyList()
        val needle = ArabicText.normalize(trimmed)
        val byNumber = trimmed.all { it.isDigit() }
        return withContext(Dispatchers.Default) {
            val results = ArrayList<HadithEntry>()
            for (book in collection.books) {
                ensureActive()
                for (line in lines("hadith/$collectionId/${book.number}.tsv")) {
                    val entry = parseHadithLine(line, collectionId, book.number, index) ?: continue
                    val hit = if (byNumber) entry.number == trimmed else ArabicText.normalize(entry.text).contains(needle)
                    if (hit) {
                        results += entry
                        if (results.size >= limit) return@withContext results
                    }
                }
            }
            results
        }
    }

    override suspend fun tafsir(source: TafsirSource, surah: Int): List<TafsirEntry>? {
        val ayahCount = meta().surahs.getOrNull(surah - 1)?.ayahCount ?: return null
        val texts = (if (source.bundled) jalalayn.get()[surah] else tafsirStore.remote(source, surah)) ?: return null
        return tafsirEntries(texts, ayahCount)
    }

    override suspend fun meaning(surah: Int): List<String> {
        val ayahCount = meta().surahs.getOrNull(surah - 1)?.ayahCount ?: return emptyList()
        val texts = pickthall.get()[surah]
        return (1..ayahCount).map { texts?.get(it).orEmpty() }
    }

    private suspend fun meta(): QuranMeta = quranMeta.get()

    private suspend fun index(): HadithIndex = hadithIndex.get()

    private fun <T> verses(path: String, parse: (Sequence<String>) -> T): T = assets.open(path).bufferedReader().useLines(parse)

    private fun read(path: String): String = assets.open(path).bufferedReader().use { it.readText() }

    /** Lines of a text asset; the stream is read fully, so callers never leak it. */
    private fun lines(path: String): Sequence<String> = assets.open(path).bufferedReader().use { it.readLines() }.asSequence()
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class ContentModule {
    @Binds
    abstract fun bindContentRepository(impl: AssetContentRepository): ContentRepository
}
