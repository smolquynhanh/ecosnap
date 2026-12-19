package com.mobile.ecosnap

import com.mobile.ecosnap.core.theme.AppTheme
import com.mobile.ecosnap.core.theme.AppThemeMode
import com.mobile.ecosnap.core.theme.SeasonalThemeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class SeasonalThemeUnitTest {

    private fun date(year: Int, month: Int, day: Int): Calendar =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, 12, 0, 0)
        }

    @Test
    fun autoMode_activatesChristmasThroughoutDecember_andRevertsToDefaultAfterwards() {
        assertFalse(SeasonalThemeManager.isWithinChristmasSeason(Calendar.NOVEMBER, 30))
        assertEquals(
            AppTheme.DEFAULT,
            SeasonalThemeManager.resolveTheme(AppThemeMode.AUTO, date(2026, Calendar.NOVEMBER, 30)),
        )

        assertTrue(SeasonalThemeManager.isWithinChristmasSeason(Calendar.DECEMBER, 1))
        assertEquals(
            AppTheme.CHRISTMAS,
            SeasonalThemeManager.resolveTheme(AppThemeMode.AUTO, date(2026, Calendar.DECEMBER, 1)),
        )

        listOf(17, 24, 25, 31).forEach { d ->
            assertEquals(
                "Expected CHRISTMAS on Dec $d",
                AppTheme.CHRISTMAS,
                SeasonalThemeManager.resolveTheme(AppThemeMode.AUTO, date(2026, Calendar.DECEMBER, d)),
            )
        }

        assertFalse(SeasonalThemeManager.isWithinChristmasSeason(Calendar.JANUARY, 1))
        assertEquals(
            AppTheme.DEFAULT,
            SeasonalThemeManager.resolveTheme(AppThemeMode.AUTO, date(2027, Calendar.JANUARY, 1)),
        )
    }

    @Test
    fun manualModes_overrideCalendarSeason() {
        val christmasDay = date(2026, Calendar.DECEMBER, 25)
        val summerDay = date(2026, Calendar.JULY, 15)

        assertEquals(AppTheme.DEFAULT, SeasonalThemeManager.resolveTheme(AppThemeMode.DEFAULT, christmasDay))
        assertEquals(AppTheme.CHRISTMAS, SeasonalThemeManager.resolveTheme(AppThemeMode.CHRISTMAS, summerDay))
    }

    @Test
    fun appThemeMode_parsesPrefValuesSafely() {
        assertEquals(AppThemeMode.AUTO, AppThemeMode.fromPref(null))
        assertEquals(AppThemeMode.AUTO, AppThemeMode.fromPref("unknown"))
        assertEquals(AppThemeMode.AUTO, AppThemeMode.fromPref("auto"))
        assertEquals(AppThemeMode.CHRISTMAS, AppThemeMode.fromPref("christmas"))
        assertEquals(AppThemeMode.DEFAULT, AppThemeMode.fromPref("default"))
    }
}
