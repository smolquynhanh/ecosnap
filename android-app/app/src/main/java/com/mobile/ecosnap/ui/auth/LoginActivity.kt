package com.mobile.ecosnap.ui.auth

import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.theme.SeasonalThemeManager
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.RoleRouter
import com.mobile.ecosnap.core.ui.hideKeyboard
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.ActivityLoginBinding
import kotlinx.coroutines.launch

class LoginActivity : BaseActivity<ActivityLoginBinding>(
    bindingInflater = ActivityLoginBinding::inflate,
    requireAuthentication = false,
) {
    override fun setupViews(savedInstanceState: Bundle?) {
        if (container.sessionManager.isLoggedIn()) {
            RoleRouter.openWorkspaceForUser(this, container.sessionManager.currentUser.value)
            return
        }

        if (SeasonalThemeManager.isChristmasActive(this)) showChristmasScenery()

        intent.getStringExtra(EXTRA_EMAIL)?.let { binding.etEmail.setText(it) }
        if (intent.getBooleanExtra(EXTRA_SESSION_EXPIRED, false)) {
            binding.tvError.text = "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại."
            binding.tvError.visible(true)
        }

        binding.btnLogin.setDebouncedClickListener { submitLogin() }
        binding.etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitLogin()
                true
            } else {
                false
            }
        }
        binding.btnRegister.setDebouncedClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
        binding.btnForgot.setDebouncedClickListener {
            startActivity(
                Intent(this, ForgotPasswordActivity::class.java)
                    .putExtra(EXTRA_EMAIL, binding.etEmail.text?.toString()?.trim().orEmpty())
            )
        }
    }

    private fun showChristmasScenery() {
        binding.christmasScenery.visible(true)
        binding.navBarFill.visible(true)
        // BaseActivity chừa padding cho thanh điều hướng; dải này nằm đúng vào phần chừa đó
        ViewCompat.setOnApplyWindowInsetsListener(binding.navBarFill) { view, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.updateLayoutParams { height = bottom }
            view.translationY = bottom.toFloat()
            insets
        }
    }

    private fun submitLogin() {
        hideKeyboard()
        val identifier = binding.etEmail.text?.toString()?.trim().orEmpty()
        val password = binding.etPassword.text?.toString().orEmpty()

        binding.tilEmail.error = null
        binding.tilPassword.error = null
        binding.tvError.visible(false)

        if (identifier.isEmpty()) {
            binding.tilEmail.error = "Vui lòng nhập email hoặc username"
            return
        }
        if (password.isEmpty()) {
            binding.tilPassword.error = "Vui lòng nhập mật khẩu"
            return
        }

        setLoading(true)
        lifecycleScope.launch {
            val res = container.ecoRepository.login(identifier, password)
            setLoading(false)
            when (res) {
                is ApiResult.Success -> {
                    RoleRouter.openWorkspaceForUser(this@LoginActivity, res.data)
                }
                is ApiResult.Error -> {
                    if (res.code == "EMAIL_NOT_CONFIRMED") {
                        startActivity(
                            Intent(this@LoginActivity, ConfirmEmailActivity::class.java)
                                .putExtra(EXTRA_EMAIL, identifier)
                                .putExtra(ConfirmEmailActivity.EXTRA_RESEND, true)
                        )
                    }
                    binding.tvError.text = res.message
                    binding.tvError.visible(true)
                }
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progress.visible(loading)
        binding.btnLogin.isEnabled = !loading
        binding.btnLogin.text = if (loading) "Đang đăng nhập…" else "Đăng nhập"
    }

    companion object {
        const val EXTRA_EMAIL = "extra_email"
        const val EXTRA_SESSION_EXPIRED = "extra_session_expired"
    }
}
