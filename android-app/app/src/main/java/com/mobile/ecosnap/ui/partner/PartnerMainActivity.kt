package com.mobile.ecosnap.ui.partner

import androidx.fragment.app.Fragment
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ui.BaseNavHostActivity

/**
 * Không gian làm việc của Trạm đối tác.
 * - Quản lý tiệm (Partner Manager): 5 tab Thống kê · Kho cây · Lịch sử đổi · Nhân sự · Quét mã (quét mã là việc phụ).
 * - Nhân viên tiệm (Partner Staff): 3 tab Quét mã · Kho cây · Lịch sử đổi (quét mã là việc chính).
 */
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
