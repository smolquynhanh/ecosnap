package com.mobile.ecosnap.ui.partner

import androidx.fragment.app.Fragment
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ui.BaseNavHostActivity

/**
 * Không gian làm việc của Trạm đối tác.
 * - Quản lý tiệm (Partner Manager): 4 tab Quét mã · Kho cây · Lịch sử đổi · Nhân sự.
 * - Nhân viên tiệm (Partner Staff): 3 tab (ẩn tab Nhân sự).
 */
class PartnerMainActivity : BaseNavHostActivity() {
    override val menuRes: Int = R.menu.menu_shop_nav

    val isManager: Boolean
        get() = container.sessionManager.currentUser.value?.isPartnerManager == true

    override fun configureMenu() {
        binding.bottomNav.menu.findItem(R.id.nav_staff)?.isVisible = isManager
    }

    override fun createFragment(itemId: Int): Fragment = when (itemId) {
        R.id.nav_stock -> PartnerStockFragment()
        R.id.nav_history -> PartnerHistoryFragment()
        R.id.nav_staff -> PartnerStaffFragment()
        else -> PartnerScanFragment()
    }
}
