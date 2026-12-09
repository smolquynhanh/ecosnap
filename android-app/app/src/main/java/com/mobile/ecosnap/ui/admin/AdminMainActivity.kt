package com.mobile.ecosnap.ui.admin

import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseNavHostActivity
import kotlinx.coroutines.launch

/**
 * Không gian Quản trị 5 tab: Tổng quan · Tài khoản · Điểm gom (badge chờ duyệt) · Danh mục · Email.
 */
class AdminMainActivity : BaseNavHostActivity() {
    override val menuRes: Int = R.menu.menu_admin_nav

    override fun createFragment(itemId: Int): Fragment = when (itemId) {
        R.id.nav_users -> AdminUsersFragment()
        R.id.nav_points -> AdminPointsFragment()
        R.id.nav_catalog -> AdminCatalogFragment()
        R.id.nav_email -> AdminEmailFragment()
        else -> AdminDashboardFragment()
    }

    override fun setupViews(savedInstanceState: Bundle?) {
        super.setupViews(savedInstanceState)
        refreshBadge()
    }

    fun openPoints() = selectTab(R.id.nav_points)

    fun setPendingBadge(count: Number) {
        val n = count.toInt()
        if (n > 0) {
            binding.bottomNav.getOrCreateBadge(R.id.nav_points).apply {
                number = n
                backgroundColor = getColor(R.color.eco_error)
                isVisible = true
            }
        } else {
            binding.bottomNav.removeBadge(R.id.nav_points)
        }
    }

    fun refreshBadge() {
        lifecycleScope.launch {
            (container.ecoRepository.listAdminCollectionPoints("pending") as? ApiResult.Success)
                ?.let { setPendingBadge(it.data.size) }
        }
    }
}
