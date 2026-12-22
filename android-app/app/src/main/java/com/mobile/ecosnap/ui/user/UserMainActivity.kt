package com.mobile.ecosnap.ui.user

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ai.ModelManager
import kotlinx.coroutines.launch
import com.mobile.ecosnap.core.ui.BaseNavHostActivity

class UserMainActivity : BaseNavHostActivity() {
    override val menuRes: Int = R.menu.menu_user_nav

    private val notifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun setupViews(savedInstanceState: Bundle?) {
        super.setupViews(savedInstanceState)
        lifecycleScope.launch { ModelManager.refresh(applicationContext, container.ecoRepository) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        intent.getIntExtra(EXTRA_TAB, 0).takeIf { it != 0 }?.let { selectTab(it) }
    }

    override fun createFragment(itemId: Int): Fragment = when (itemId) {
        R.id.nav_map -> MapFragment()
        R.id.nav_plants -> PlantsFragment()
        R.id.nav_history -> HistoryFragment()
        R.id.nav_profile -> ProfileFragment()
        else -> HomeFragment()
    }

    companion object {
        const val EXTRA_TAB = "extra_tab"
    }
}
