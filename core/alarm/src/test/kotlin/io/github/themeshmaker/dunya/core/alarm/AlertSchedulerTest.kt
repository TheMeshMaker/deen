/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.core.alarm

import android.app.AlarmManager
import android.app.Application
import io.github.themeshmaker.dunya.core.datastore.toPreferences
import io.github.themeshmaker.dunya.core.domain.AlertPlanner
import io.github.themeshmaker.dunya.core.model.AlertMode
import io.github.themeshmaker.dunya.core.model.AlertSettings
import io.github.themeshmaker.dunya.core.model.CalculationMethod
import io.github.themeshmaker.dunya.core.model.Coordinates
import io.github.themeshmaker.dunya.core.model.LocationSource
import io.github.themeshmaker.dunya.core.model.PlannedAlert
import io.github.themeshmaker.dunya.core.model.Prayer
import io.github.themeshmaker.dunya.core.model.PrayerSettings
import io.github.themeshmaker.dunya.core.model.SavedLocation
import io.github.themeshmaker.dunya.core.prayer.HijriCalendar
import io.github.themeshmaker.dunya.core.prayer.PrayerTimeCalculator
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlertSchedulerTest {
    private class SetClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
    }

    private val riyadh = SavedLocation("Riyadh", null, "SA", Coordinates(24.6877, 46.7219), ZoneId.of("Asia/Riyadh"), LocationSource.MANUAL)
    private val settings = PrayerSettings(CalculationMethod.UMM_AL_QURA)
    private val calculator = PrayerTimeCalculator(HijriCalendar())
    private val date = LocalDate.of(2026, 10, 9)
    private val dhuhr = calculator.prayerDay(date, riyadh.coordinates, settings)[Prayer.DHUHR]
    private val dhuhrTomorrow = calculator.prayerDay(date.plusDays(1), riyadh.coordinates, settings)[Prayer.DHUHR]

    private val context = RuntimeEnvironment.getApplication()
    private val clock = SetClock(dhuhr.minusSeconds(60))
    private val state = AlarmStateStore(context)
    private val scheduler = AlertScheduler(context, state, AlertPlanner(calculator), clock)

    @Before
    fun planBeforeDhuhr() = runBlocking<Unit> {
        setAlerts(AlertSettings())
        scheduler.rescheduleAll("test")
    }

    private suspend fun setAlerts(alerts: AlertSettings) =
        state.setInputs(riyadh.toPreferences(), settings.toPreferences(), alerts.toPreferences())

    private fun alarmTimes(): List<Long> =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.map { it.triggerAtMs }

    private fun plannedDhuhr(): PlannedAlert? = runBlocking { state.planned().firstOrNull { it.prayer == Prayer.DHUHR } }

    @Test
    fun openingTheAppWhileAnAlarmIsLateKeepsTheAlarm() = runBlocking<Unit> {
        clock.now = dhuhr.plusSeconds(180)
        scheduler.rescheduleAll("app opened")
        assertEquals(dhuhr, plannedDhuhr()?.at)
        assertTrue(dhuhr.toEpochMilli() in alarmTimes())
    }

    @Test
    fun aDeliveredAlarmMovesToTheNextDay() = runBlocking<Unit> {
        clock.now = dhuhr.plusSeconds(1)
        scheduler.delivered(plannedDhuhr()!!)
        scheduler.rescheduleAll("fired")
        assertEquals(dhuhrTomorrow, plannedDhuhr()?.at)
        assertTrue(dhuhr.toEpochMilli() !in alarmTimes())
    }

    @Test
    fun aLateAlarmTheUserHasSinceSilencedIsCancelled() = runBlocking<Unit> {
        clock.now = dhuhr.plusSeconds(180)
        setAlerts(AlertSettings(modes = AlertSettings.DEFAULT_MODES + (Prayer.DHUHR to AlertMode.SILENT)))
        scheduler.rescheduleAll("settings")
        assertEquals(null, plannedDhuhr())
        assertTrue(dhuhr.toEpochMilli() !in alarmTimes())
    }

    @Test
    fun anAlarmPastTheGraceIsPlannedAgainForTomorrow() = runBlocking<Unit> {
        clock.now = dhuhr.plus(MISSED_GRACE).plusSeconds(60)
        scheduler.rescheduleAll("app opened")
        assertEquals(dhuhrTomorrow, plannedDhuhr()?.at)
    }
}
