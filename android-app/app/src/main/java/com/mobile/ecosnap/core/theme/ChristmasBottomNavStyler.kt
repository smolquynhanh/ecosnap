package com.mobile.ecosnap.core.theme

import com.google.android.material.bottomnavigation.BottomNavigationView
import com.mobile.ecosnap.R

object ChristmasBottomNavStyler {

    private val christmasIcons: Map<Int, Int> = mapOf(
        R.id.nav_home to R.drawable.ic_xmas_nav_home,
        R.id.nav_history to R.drawable.ic_xmas_nav_history,
        R.id.nav_plants to R.drawable.ic_xmas_nav_plants,
        R.id.nav_map to R.drawable.ic_xmas_nav_map,
        R.id.nav_profile to R.drawable.ic_xmas_nav_profile,
        R.id.nav_dashboard to R.drawable.ic_xmas_nav_dashboard,
        R.id.nav_users to R.drawable.ic_xmas_nav_users,
        R.id.nav_points to R.drawable.ic_xmas_nav_points,
        R.id.nav_catalog to R.drawable.ic_xmas_nav_catalog,
        R.id.nav_email to R.drawable.ic_xmas_nav_email,
        R.id.nav_scan to R.drawable.ic_xmas_nav_scan,
        R.id.nav_stock to R.drawable.ic_xmas_nav_stock,
        R.id.nav_stats to R.drawable.ic_xmas_nav_stats,
        R.id.nav_staff to R.drawable.ic_xmas_nav_users,
    )

    fun applyIfActive(bottomNav: BottomNavigationView) {
        val ctx = bottomNav.context
        if (!SeasonalThemeManager.isChristmasActive(ctx)) return

        // Tắt tint để vector giữ nguyên màu
        bottomNav.itemIconTintList = null
        bottomNav.itemIconSize = (28 * ctx.resources.displayMetrics.density).toInt()
        bottomNav.itemTextAppearanceActive = R.style.Eco_BottomNav_Label_ChristmasActive

        val menu = bottomNav.menu
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            christmasIcons[item.itemId]?.let { iconRes ->
                item.setIcon(iconRes)
            }
        }
    }
}
