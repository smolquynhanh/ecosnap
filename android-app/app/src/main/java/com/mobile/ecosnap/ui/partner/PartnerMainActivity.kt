package com.mobile.ecosnap.ui.partner

import androidx.fragment.app.Fragment
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ui.BaseNavHostActivity

class PartnerMainActivity : BaseNavHostActivity() {
    override val menuRes: Int
        get() = if (isManager) R.menu.menu_manager_nav else R.menu.menu_shop_nav

    val isManager: Boolean
        get() = container.sessionManager.currentUser.value?.isPartnerManager == true

    override fun createFragment(itemId: Int): Fragment = when (itemId) {
        R.id.nav_stats -> PartnerStatsFragment()
        R.id.nav_stock -> PartnerStockFragment()
        R.id.nav_history -> PartnerHistoryFragment()
        R.id.nav_staff -> PartnerStaffFragment()
        else -> PartnerScanFragment()
    }
}
