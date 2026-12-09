package com.mobile.ecosnap.core.ui

import android.os.Bundle
import android.view.LayoutInflater
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.viewbinding.ViewBinding
import com.mobile.ecosnap.AppContainer
import com.mobile.ecosnap.EcoSnapApp
import kotlinx.coroutines.launch

/**
 * Lớp Activity cơ sở dùng chung cho các màn hình con (Edge-to-Edge, ViewBinding, tự động xử lý 401 hết phiên).
 */
abstract class BaseActivity<VB : ViewBinding>(
    private val bindingInflater: (LayoutInflater) -> VB,
    private val requireAuthentication: Boolean = true,
) : AppCompatActivity() {

    protected lateinit var binding: VB
        private set

    protected val container: AppContainer by lazy { (application as EcoSnapApp).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (requireAuthentication && !container.sessionManager.isLoggedIn()) {
            RoleRouter.navigateToLogin(this)
            return
        }

        enableEdgeToEdge()
        binding = bindingInflater(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()

        if (requireAuthentication) {
            observeUnauthorizedEvents()
        }

        setupViews(savedInstanceState)
        observeState()
    }

    protected open fun setupViews(savedInstanceState: Bundle?) = Unit
    protected open fun observeState() = Unit

    private fun applySystemBarInsets() {
        val l = binding.root.paddingLeft
        val t = binding.root.paddingTop
        val r = binding.root.paddingRight
        val b = binding.root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom)
            insets
        }
    }

    private fun observeUnauthorizedEvents() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.sessionManager.sessionExpiredEvents.collect {
                    RoleRouter.navigateToLogin(this@BaseActivity, expiredMessage = true)
                }
            }
        }
    }
}
