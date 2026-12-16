package com.mobile.ecosnap.ui.user

import android.content.Intent
import android.os.Bundle
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.hideKeyboard
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.toast
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.Validators
import com.mobile.ecosnap.databinding.ActivityChangePasswordBinding
import com.mobile.ecosnap.ui.auth.ForgotPasswordActivity
import kotlinx.coroutines.launch

class ChangePasswordActivity : BaseActivity<ActivityChangePasswordBinding>(
    bindingInflater = ActivityChangePasswordBinding::inflate,
    requireAuthentication = true,
) {
    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)

        binding.etCurrentPassword.doAfterTextChanged { binding.tilCurrentPassword.error = null }
        binding.etNewPassword.doAfterTextChanged { binding.tilNewPassword.error = null }
        binding.etConfirmPassword.doAfterTextChanged { binding.tilConfirmPassword.error = null }

        binding.btnSavePassword.setDebouncedClickListener { submitChangePassword() }
        binding.btnForgotPassword.setDebouncedClickListener {
            startActivity(
                Intent(this, ForgotPasswordActivity::class.java)
                    .putExtra(
                        com.mobile.ecosnap.ui.auth.LoginActivity.EXTRA_EMAIL,
                        container.sessionManager.currentUser.value?.email.orEmpty(),
                    )
            )
        }
    }

    private fun submitChangePassword() {
        hideKeyboard()
        binding.tilCurrentPassword.error = null
        binding.tilNewPassword.error = null
        binding.tilConfirmPassword.error = null
        binding.tvError.visible(false)

        val currentPass = binding.etCurrentPassword.text?.toString().orEmpty()
        val newPass = binding.etNewPassword.text?.toString().orEmpty()
        val confirmPass = binding.etConfirmPassword.text?.toString().orEmpty()

        if (currentPass.isEmpty()) {
            binding.tilCurrentPassword.error = "Vui lòng nhập mật khẩu hiện tại"
            return
        }
        Validators.validatePasswordForRegister(newPass)?.let { err ->
            binding.tilNewPassword.error = err
            return
        }
        if (newPass == currentPass) {
            binding.tilNewPassword.error = "Mật khẩu mới phải khác mật khẩu hiện tại"
            return
        }
        Validators.validateConfirmPassword(newPass, confirmPass)?.let { err ->
            binding.tilConfirmPassword.error = err
            return
        }

        binding.btnSavePassword.isEnabled = false
        binding.btnSavePassword.text = "Đang cập nhật…"

        lifecycleScope.launch {
            when (val res = container.ecoRepository.changePassword(currentPass, newPass)) {
                is ApiResult.Success -> {
                    toast("Đổi mật khẩu thành công")
                    finish()
                }
                is ApiResult.Error -> {
                    binding.btnSavePassword.isEnabled = true
                    binding.btnSavePassword.text = "Cập nhật mật khẩu"
                    if (res.code == "WRONG_PASSWORD") {
                        binding.tilCurrentPassword.error = res.message
                    } else {
                        binding.tvError.text = res.message
                        binding.tvError.visible(true)
                    }
                }
            }
        }
    }
}
