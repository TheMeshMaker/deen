/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.core.prayer

import io.github.themeshmaker.dunya.core.model.CalculationMethod
import io.github.themeshmaker.dunya.core.model.Coordinates
import io.github.themeshmaker.dunya.core.model.HighLatitudeRule
import io.github.themeshmaker.dunya.core.model.Prayer
import io.github.themeshmaker.dunya.core.model.PrayerSettings
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** In the far north the sun stays up (or down) for weeks: every day of the year must still have six times in order. */
class PolarTimesTest {
    private val calculator = PrayerTimeCalculator(HijriCalendar())
    private val places = mapOf(
        "London" to Coordinates(51.5, -0.12),
        "Oslo" to Coordinates(59.91, 10.75),
        "Reykjavik" to Coordinates(64.15, -21.94),
        "Tromsø" to Coordinates(69.65, 18.96),
        "Murmansk" to Coordinates(68.97, 33.09),
        "Longyearbyen" to Coordinates(78.22, 15.65),
        "Ushuaia" to Coordinates(-54.8, -68.3)
    )

    @Test
    fun everyDayHasSixTimesInOrder() {
        val problems = buildList {
            for ((name, at) in places) {
                for (method in CalculationMethod.entries) {
                    for (rule in HighLatitudeRule.entries) {
                        val bad = (0L until 365L step 5).map { LocalDate.of(2026, 1, 1).plusDays(it) }.mapNotNull { date ->
                            runCatching {
                                val times = calculator.prayerDay(date, at, PrayerSettings(method, highLatitudeRule = rule)).let { d ->
                                    Prayer.entries.map { d[it] }
                                }
                                if (times == times.sorted()) null else "$date $times"
                            }.getOrElse { "$date ${it::class.simpleName} ${it.message}" }
                        }
                        if (bad.isNotEmpty()) add("$name $method $rule: ${bad.size} bad, first ${bad.first()}")
                    }
                }
            }
        }
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }
}
