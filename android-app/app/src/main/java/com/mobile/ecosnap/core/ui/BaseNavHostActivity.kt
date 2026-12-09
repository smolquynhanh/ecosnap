package com.mobile.ecosnap.core.ui

import android.os.Bundle
import androidx.annotation.MenuRes
import androidx.fragment.app.Fragment
import com.mobile.ecosnap.R
import com.mobile.ecosnap.databinding.ActivityMainNavBinding

/**
 * Khung điều hướng BottomNavigation dùng chung cho cả 3 không gian vai trò (`User`, `Partner`, `Admin`).
 * Giữ nguyên trạng thái cuộn và dữ liệu của từng tab thông qua cơ chế `add` / `show` / `hide` Fragment.
 */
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
