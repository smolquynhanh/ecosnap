package com.mobile.ecosnap.core.theme

import android.content.Context
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.StyleRes
import com.mobile.ecosnap.R
import java.util.Calendar

enum class AppTheme {
    DEFAULT,

    CHRISTMAS,
}

enum class AppThemeMode(val prefValue: String) {
    /** Bật giao diện Noel từ 01/12 đến hết 31/12. */
    AUTO("auto"),

    CHRISTMAS("christmas"),

    DEFAULT("default");

    companion object {
        fun fromPref(value: String?): AppThemeMode =
            entries.firstOrNull { it.prefValue == value } ?: AUTO
    }
}

object SeasonalThemeManager {

    private const val PREFS_NAME = "ecosnap_theme_prefs"
    private const val KEY_THEME_MODE = "seasonal_theme_mode"

    const val CHRISTMAS_MONTH = Calendar.DECEMBER
    const val CHRISTMAS_START_DAY = 1
    const val CHRISTMAS_END_DAY = 31

    /** [month] theo hằng số của [Calendar] (0-based). */
    fun isWithinChristmasSeason(month: Int, dayOfMonth: Int): Boolean =
        month == CHRISTMAS_MONTH && dayOfMonth in CHRISTMAS_START_DAY..CHRISTMAS_END_DAY

    fun isWithinChristmasSeason(calendar: Calendar = Calendar.getInstance()): Boolean =
        isWithinChristmasSeason(
            month = calendar.get(Calendar.MONTH),
            dayOfMonth = calendar.get(Calendar.DAY_OF_MONTH),
        )

    fun resolveTheme(mode: AppThemeMode, calendar: Calendar = Calendar.getInstance()): AppTheme =
        when (mode) {
            AppThemeMode.AUTO -> if (isWithinChristmasSeason(calendar)) AppTheme.CHRISTMAS else AppTheme.DEFAULT
            AppThemeMode.CHRISTMAS -> AppTheme.CHRISTMAS
            AppThemeMode.DEFAULT -> AppTheme.DEFAULT
        }

    fun getMode(context: Context): AppThemeMode {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppThemeMode.fromPref(prefs.getString(KEY_THEME_MODE, AppThemeMode.AUTO.prefValue))
    }

    fun setMode(context: Context, mode: AppThemeMode) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_THEME_MODE, mode.prefValue).apply()
    }

    fun activeTheme(context: Context, calendar: Calendar = Calendar.getInstance()): AppTheme =
        resolveTheme(getMode(context), calendar)

    fun isChristmasActive(context: Context, calendar: Calendar = Calendar.getInstance()): Boolean =
        activeTheme(context, calendar) == AppTheme.CHRISTMAS

    @StyleRes
    fun resolveThemeRes(
        context: Context,
        isDark: Boolean = false,
        calendar: Calendar = Calendar.getInstance(),
    ): Int = when (activeTheme(context, calendar)) {
        AppTheme.CHRISTMAS -> if (isDark) R.style.Theme_EcoSnap_Christmas_Dark else R.style.Theme_EcoSnap_Christmas
        AppTheme.DEFAULT -> if (isDark) R.style.Theme_EcoSnap_Dark else R.style.Theme_EcoSnap
    }

    @StyleRes
    fun resolveSplashThemeRes(
        context: Context,
        calendar: Calendar = Calendar.getInstance(),
    ): Int = when (activeTheme(context, calendar)) {
        AppTheme.CHRISTMAS -> R.style.Theme_EcoSnap_Christmas_Splash
        AppTheme.DEFAULT -> R.style.Theme_EcoSnap_Splash
    }

    fun modeDisplayLabel(context: Context, calendar: Calendar = Calendar.getInstance()): String {
        val mode = getMode(context)
        val active = resolveTheme(mode, calendar)
        return when (mode) {
            AppThemeMode.AUTO -> if (active == AppTheme.CHRISTMAS) {
                "Tự động theo mùa · Đang bật Giáng sinh"
            } else {
                "Tự động theo mùa · Đang dùng Mặc định"
            }
            AppThemeMode.CHRISTMAS -> "Giáng sinh (Noel)"
            AppThemeMode.DEFAULT -> "Mặc định (EcoSnap)"
        }
    }
}

@ColorInt
fun Context.themeColor(@AttrRes attrRes: Int): Int {
    val tv = TypedValue()
    check(theme.resolveAttribute(attrRes, tv, true)) {
        "Unable to resolve theme color attribute: $attrRes"
    }
    return if (tv.resourceId != 0) getColor(tv.resourceId) else tv.data
}
