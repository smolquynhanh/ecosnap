package com.mobile.ecosnap.ui.auth

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.hideKeyboard
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.ActivityRegisterBinding
import kotlinx.coroutines.launch

class RegisterActivity : BaseActivity<ActivityRegisterBinding>(
    bindingInflater = ActivityRegisterBinding::inflate,
    requireAuthentication = false,
) {
    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)
        binding.btnRegister.setDebouncedClickListener { submit() }
    }

    private fun submit() {
        hideKeyboard()
        listOf(binding.tilName, binding.tilEmail, binding.tilPassword, binding.tilPassword2).forEach { it.error = null }
        binding.tvError.visible(false)

        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val email = binding.etEmail.text?.toString()?.trim().orEmpty()
        val p1 = binding.etPassword.text?.toString().orEmpty()
        val p2 = binding.etPassword2.text?.toString().orEmpty()

        var valid = true
        if (name.isEmpty()) {
            binding.tilName.error = "Cho chúng tôi biết tên bạn nhé"
            valid = false
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.tilEmail.error = "Email chưa đúng định dạng"
            valid = false
        }
        if (p1.length < 6) {
            binding.tilPassword.error = "Mật khẩu cần ít nhất 6 ký tự"
            valid = false
        }
        if (p1 != p2) {
            binding.tilPassword2.error = "Hai mật khẩu chưa khớp"
            valid = false
        }
        if (!valid) return

        binding.progress.visible(true)
        binding.btnRegister.isEnabled = false

        lifecycleScope.launch {
            val res = container.ecoRepository.register(email = email, password = p1, fullName = name)
            binding.progress.visible(false)
            binding.btnRegister.isEnabled = true
            when (res) {
                is ApiResult.Success -> {
                    startActivity(
                        Intent(this@RegisterActivity, ConfirmEmailActivity::class.java)
                            .putExtra(LoginActivity.EXTRA_EMAIL, email)
                    )
                    finish()
                }
                is ApiResult.Error -> {
                    binding.tvError.text = res.message
                    binding.tvError.visible(true)
                }
            }
        }
    }
}
