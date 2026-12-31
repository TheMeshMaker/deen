/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.core.datastore

import androidx.datastore.core.DataStore
import io.github.themeshmaker.dunya.core.model.ChallengeKind
import io.github.themeshmaker.dunya.core.model.QuranPosition
import io.github.themeshmaker.dunya.core.model.TasbihState
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityDataSourceTest {

    private class InMemoryDataStore(initial: ActivityPreferences = ActivityPreferences()) : DataStore<ActivityPreferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<ActivityPreferences> = state
        override suspend fun updateData(transform: suspend (t: ActivityPreferences) -> ActivityPreferences): ActivityPreferences =
            transform(state.value).also { state.value = it }
    }

    private val day = LocalDate.of(2026, 10, 10)

    @Test
    fun adhkarCountsBelongToOneDay() = runTest {
        val source = ActivityDataSource(InMemoryDataStore())
        source.setAdhkarCount(day, "morning/3", 2)
        source.setAdhkarCount(day, "evening/1", 1)
        assertEquals(mapOf("morning/3" to 2, "evening/1" to 1), source.activity.first().adhkarCountsOn(day))
        assertTrue(source.activity.first().adhkarCountsOn(day.plusDays(1)).isEmpty())

        // The first count of a new day drops yesterday's.
        source.setAdhkarCount(day.plusDays(1), "morning/1", 1)
        assertEquals(mapOf("morning/1" to 1), source.activity.first().adhkarCountsOn(day.plusDays(1)))

        source.resetAdhkar(day.plusDays(1), "morning")
        assertTrue(source.activity.first().adhkarCountsOn(day.plusDays(1)).isEmpty())
    }

    @Test
    fun bookmarksToggleAndReadingPositionAndTasbihSurviveTheFileFormat() = runTest {
        val store = InMemoryDataStore()
        val source = ActivityDataSource(store)
        source.setLastRead(QuranPosition(18, 23))
        source.toggleBookmark(QuranPosition(2, 255))
        source.toggleBookmark(QuranPosition(36, 1))
        source.toggleBookmark(QuranPosition(36, 1))
        source.setTasbih(TasbihState(dhikrId = "istighfar", count = 12, target = 100, day = day, todayTotal = 40, allTimeTotal = 1_000))

        val serializer = ActivityPreferencesSerializer()
        val bytes = ByteArrayOutputStream().also { serializer.writeTo(store.data.first(), it) }.toByteArray()
        val reloaded = ActivityDataSource(InMemoryDataStore(serializer.readFrom(bytes.inputStream()))).activity.first()
        assertEquals(QuranPosition(18, 23), reloaded.lastRead)
        assertEquals(listOf(QuranPosition(2, 255)), reloaded.bookmarks)
        assertEquals(TasbihState("istighfar", 12, 100, day, 40, 1_000), reloaded.tasbih)
    }

    @Test
    fun otherReadingLeavesTheKhatmahWhereItIs() = runTest {
        // A plan saved by an older version has no place of its own yet: it starts from the last verse read.
        val source = ActivityDataSource(
            InMemoryDataStore(ActivityPreferences(lastRead = PositionPreferences(2, 142), khatmah = KhatmahPreferences("2026-10-01", 30)))
        )
        source.setLastRead(QuranPosition(18, 1))
        assertEquals(QuranPosition(2, 142), source.activity.first().khatmah?.reached)
        assertEquals(QuranPosition(18, 1), source.activity.first().lastRead)

        source.setLastRead(QuranPosition(2, 150), khatmah = true)
        assertEquals(QuranPosition(2, 150), source.activity.first().khatmah?.reached)
    }

    @Test
    fun dailyChallengesAreKeptByDayAndSurviveTheFileFormat() = runTest {
        val store = InMemoryDataStore()
        val source = ActivityDataSource(store)
        source.setChallengeDone(day, ChallengeKind.TASBIH, true)
        source.setChallengeDone(day, ChallengeKind.DUA, true)
        source.setChallengeDone(day, ChallengeKind.QURAN, true)
        source.setChallengeDone(day, ChallengeKind.QURAN, false)
        source.setChallengeDone(day.minusDays(1), ChallengeKind.QURAN, true)
        source.setChallengeDone(day.minusDays(1), ChallengeKind.QURAN, false)
        assertEquals(listOf("DUA", "TASBIH"), store.data.first().challenges[day.toString()])
        // A day with nothing left done is dropped.
        assertTrue(day.minusDays(1).toString() !in store.data.first().challenges)

        val serializer = ActivityPreferencesSerializer()
        val bytes = ByteArrayOutputStream().also { serializer.writeTo(store.data.first(), it) }.toByteArray()
        val reloaded = ActivityDataSource(InMemoryDataStore(serializer.readFrom(bytes.inputStream()))).activity.first()
        assertEquals(mapOf(day to setOf(ChallengeKind.DUA, ChallengeKind.TASBIH)), reloaded.challenges)
    }
}
