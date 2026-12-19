package com.mobile.ecosnap.core.ui

import android.os.Bundle
import androidx.annotation.MenuRes
import androidx.fragment.app.Fragment
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.theme.ChristmasBottomNavStyler
import com.mobile.ecosnap.databinding.ActivityMainNavBinding

/** Dùng add/show/hide thay vì replace để giữ vị trí cuộn và dữ liệu của từng tab. */
abstract class BaseNavHostActivity : BaseActivity<ActivityMainNavBinding>(
    bindingInflater = ActivityMainNavBinding::inflate,
    requireAuthentication = true,
) {
    @get:MenuRes
    abstract val menuRes: Int

    abstract fun createFragment(itemId: Int): Fragment

    protected open fun configureMenu() = Unit

    override fun setupViews(savedInstanceState: Bundle?) {
        binding.bottomNav.menu.clear()
        binding.bottomNav.inflateMenu(menuRes)
        configureMenu()
        ChristmasBottomNavStyler.applyIfActive(binding.bottomNav)

        binding.bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }

        if (savedInstanceState == null) {
            val firstVisibleId = (0 until binding.bottomNav.menu.size())
                .map { binding.bottomNav.menu.getItem(it) }
                .firstOrNull { it.isVisible }
                ?.itemId
            if (firstVisibleId != null) {
                showTab(firstVisibleId)
            }
        }
    }

    fun selectTab(itemId: Int) {
        binding.bottomNav.selectedItemId = itemId
    }

    private fun showTab(itemId: Int) {
        val fm = supportFragmentManager
        val tag = "tab_$itemId"
        val tx = fm.beginTransaction().setReorderingAllowed(true)
        fm.fragments.forEach { frag ->
            if (frag.tag?.startsWith("tab_") == true) {
                tx.hide(frag)
            }
        }
        val existing = fm.findFragmentByTag(tag)
        if (existing == null) {
            tx.add(R.id.container, createFragment(itemId), tag)
        } else {
            tx.show(existing)
        }
        tx.commit()
    }
}
