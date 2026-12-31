/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.core.content

import io.github.themeshmaker.dunya.core.model.GradeKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parses the real bundled assets, so a broken content build fails here and not on a phone. */
class ContentAssetsTest {

    private fun asset(path: String) = File("src/main/assets/$path")

    private val quran by lazy { asset("quran/quran-uthmani.txt").useLines { parseQuranText(it) } }
    private val meta by lazy { parseQuranMeta(asset("quran/quran-meta.json").readText()) }

    @Test
    fun quranHasEverySurahAndVerse() {
        assertEquals(114, quran.size)
        assertEquals(6236, quran.values.sumOf { it.size })
        meta.surahs.forEach { surah -> assertEquals("surah ${surah.number}", surah.ayahCount, quran.getValue(surah.number).size) }
        assertEquals(30, meta.juz.size)
    }

    @Test
    fun bismillahIsSplitOffExceptForAlFatihahAndAtTawbah() {
        assertNull(quran.getValue(1).first().bismillah)
        assertNull(quran.getValue(9).first().bismillah)
        val baqarah = quran.getValue(2).first()
        assertEquals(quran.getValue(1).first().text, baqarah.bismillah)
        assertEquals("الٓمٓ", baqarah.text)
        // At-Tin is written with an extra shadda on the first letter; it must still be recognised.
        assertNotNull(quran.getValue(95).first().bismillah)
        (2..114).filter { it != 9 }.forEach { assertNotNull("surah $it", quran.getValue(it).first().bismillah) }
    }

    @Test
    fun everydaySpellingFindsTheUthmaniText() {
        fun found(query: String, surah: Int, ayah: Int) = assertTrue(
            "$query not found in $surah:$ayah",
            ArabicText.skeleton(query) in ArabicText.skeleton(quran.getValue(surah)[ayah - 1].text)
        )
        found("الحمد لله رب العالمين", 1, 2)
        found("الرحمن الرحيم", 1, 3)
        found("مالك يوم الدين", 1, 4)
        found("ويقيمون الصلاة", 2, 3)
        found("وآتوا الزكاة", 2, 43)
        found("إبراهيم", 2, 124)
        found("يا أيها الذين آمنوا", 2, 153)
        found("شهر رمضان الذي أنزل فيه القرآن", 2, 185)
        found("الله لا إله إلا هو الحي القيوم", 2, 255)
        found("السماوات", 2, 255)
        found("الليل", 2, 164)
        found("التوراة", 3, 3)
        found("يسألونك", 2, 189)
        found("النبيين", 2, 61)
        found("داود", 2, 251)
        found("قل هو الله أحد", 112, 1)
    }

    @Test
    fun adhkarParseAndEveryQuranReferenceExists() {
        val categories = parseAdhkar(asset("adhkar.json").readText())
        assertTrue(categories.size >= 9)
        assertTrue(categories.first { it.id == "morning" }.items.size > 20)
        categories.flatMap { it.items }.forEach { dhikr ->
            assertTrue("dhikr ${dhikr.id} has nothing to recite", dhikr.text != null || dhikr.isQuran)
            assertTrue(dhikr.translation.isNotBlank())
            assertTrue(dhikr.reference.ar!!.isNotBlank() && dhikr.reference.en!!.isNotBlank())
            val reward = dhikr.virtue ?: dhikr.sunnah
            assertTrue("dhikr ${dhikr.id} shows no reward", reward?.en?.isNotBlank() == true)
            dhikr.quran.forEach { range ->
                val verses = quran.getValue(range.surah)
                assertTrue("${range.surah}:${range.to}", range.from >= 1 && range.to <= verses.size && range.from <= range.to)
            }
        }
    }

    @Test
    fun nawawiAndFactsAreComplete() {
        val nawawi = parseNawawi(asset("hadith/nawawi40.json").readText())
        assertEquals((1..42).toList(), nawawi.map { it.number })
        nawawi.forEach { assertTrue(it.arabic.isNotBlank() && it.english.isNotBlank()) }

        val facts = parseFacts(asset("prophet-facts.json").readText())
        assertTrue(facts.size >= 60)
        facts.forEach { assertTrue(it.text.ar!!.contains("ﷺ") && it.text.en!!.contains("ﷺ")) }
    }

    @Test
    fun hadithCollectionsIndexMatchesTheBookFiles() {
        val index = parseHadithIndex(asset("hadith/collections.json").readText())
        assertEquals(
            listOf("bukhari", "muslim", "abudawud", "tirmidhi", "nasai", "ibnmajah", "malik", "qudsi"),
            index.collections.map {
                it.id
            }
        )
        index.collections.forEach { collection ->
            var total = 0
            collection.books.forEach { book ->
                val entries = asset("hadith/${collection.id}/${book.number}.tsv").readLines().mapNotNull {
                    parseHadithLine(it, collection.id, book.number, index)
                }
                assertEquals("${collection.id}/${book.number}", book.count, entries.size)
                total += entries.size
            }
            assertEquals(collection.id, collection.count, total)
        }
    }

    @Test
    fun gradesResolve() {
        val index = parseHadithIndex(asset("hadith/collections.json").readText())
        val first = parseHadithLine(asset("hadith/abudawud/1.tsv").readLines().first(), "abudawud", 1, index)!!
        assertEquals("1", first.number)
        assertEquals("Al-Albani", first.grade!!.grader.en)
        assertEquals(GradeKind.AUTHENTIC, first.grade!!.kind)
        val bukhari = parseHadithLine(asset("hadith/bukhari/1.tsv").readLines().first(), "bukhari", 1, index)!!
        assertNull(bukhari.grade)
        assertTrue(ArabicText.normalize(bukhari.text).contains("انما الاعمال بالنيات"))
    }

    @Test
    fun arabicSearchIgnoresDiacriticsAndSpellingVariants() {
        assertEquals("انما الاعمال بالنيات", ArabicText.normalize("إِنَّمَا الْأَعْمَالُ بِالنِّيَّاتِ"))
        assertTrue(ArabicText.normalize("صَلاَةٌ").contains(ArabicText.normalize("صلاة")))
    }

    @Test
    fun jalalaynCoversEveryVerseAndGroupedVersesPointBack() {
        val jalalayn = asset("tafsir/jalalayn.tsv").useLines { parseVerseTsv(it) }
        assertEquals(114, jalalayn.size)
        meta.surahs.forEach { surah ->
            val entries = tafsirEntries(jalalayn.getValue(surah.number), surah.ayahCount)
            assertEquals(surah.ayahCount, entries.size)
            entries.forEach { e -> assertTrue("${surah.number}:${e.ayah}", e.text.isNotBlank()) }
        }
        val baqarah = tafsirEntries(jalalayn.getValue(2), 286)
        assertEquals(81, baqarah[81].coveredBy)
    }

    @Test
    fun pickthallHasEveryVerse() {
        val meaning = asset("quran/pickthall.tsv").useLines { parseVerseTsv(it) }
        assertEquals(6236, meaning.values.sumOf { it.size })
        assertTrue(meaning.getValue(1).getValue(1).startsWith("In the name of Allah"))
    }

    @Test
    fun htmlIsStrippedFromDownloadedTafsir() {
        assertEquals("a\n\nb c", cleanHtml("<p>a</p><span>b</span>&nbsp;c"))
    }
}
