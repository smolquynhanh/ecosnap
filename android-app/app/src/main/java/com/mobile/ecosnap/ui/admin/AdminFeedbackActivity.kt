package com.mobile.ecosnap.ui.admin

import android.os.Bundle
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.databinding.ActivityFragmentHostBinding

class AdminFeedbackActivity : BaseActivity<ActivityFragmentHostBinding>(
    bindingInflater = ActivityFragmentHostBinding::inflate,
    requireAuthentication = true,
) {
    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar, "Phản hồi AI & dữ liệu train")
        binding.toolbar.inflateMenu(R.menu.menu_admin_feedback)
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_mark_trained) {
                (supportFragmentManager.findFragmentById(R.id.fragmentContainer) as? AdminFeedbackFragment)
                    ?.confirmMarkTrained()
                true
            } else false
        }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, AdminFeedbackFragment())
                .commit()
        }
    }
}
