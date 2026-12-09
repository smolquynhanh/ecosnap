package com.mobile.ecosnap.ui.auth

import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.RoleRouter
import com.mobile.ecosnap.core.ui.ServerSettingsDialog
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

        intent.getStringExtra(EXTRA_EMAIL)?.let { binding.etEmail.setText(it) }
        if (intent.getBooleanExtra(EXTRA_SESSION_EXPIRED, false)) {
            binding.tvError.text = "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại."
            binding.tvError.visible(true)
        }
        updateServerLabel()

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
        binding.btnServer.setDebouncedClickListener {
            ServerSettingsDialog.show(this) { updateServerLabel() }
        }

        // 4 Chip điền nhanh cho đủ cả 4 vai trò (Customer · Partner Manager · Partner Staff · Admin)
        binding.chipDemoUser.setOnClickListener { fillCredentials("user@ecosnap.local", "EcoUser@2026") }
        binding.chipDemoShop.setOnClickListener { fillCredentials("shop@ecosnap.local", "EcoShop@2026") }
        binding.chipDemoStaff.setOnClickListener { fillCredentials("staff@ecosnap.local", "EcoStaff@2026") }
        binding.chipDemoAdmin.setOnClickListener { fillCredentials("admin@ecosnap.local", "EcoAdmin@2026") }
    }

    private fun fillCredentials(email: String, password: String) {
        binding.etEmail.setText(email)
        binding.etPassword.setText(password)
        binding.tilEmail.error = null
        binding.tilPassword.error = null
        binding.tvError.visible(false)
    }

    private fun updateServerLabel() {
        binding.btnServer.text = "Máy chủ: ${container.sessionManager.getDisplayServerLabel()}"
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
