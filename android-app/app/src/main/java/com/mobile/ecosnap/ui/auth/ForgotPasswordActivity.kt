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
import com.mobile.ecosnap.core.ui.toast
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.ActivityForgotPasswordBinding
import kotlinx.coroutines.launch

class ForgotPasswordActivity : BaseActivity<ActivityForgotPasswordBinding>(
    bindingInflater = ActivityForgotPasswordBinding::inflate,
    requireAuthentication = false,
) {
    private var step = 1

    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)
        intent.getStringExtra(LoginActivity.EXTRA_EMAIL)?.let { binding.etEmail.setText(it) }
        binding.btnSubmit.setDebouncedClickListener {
            if (step == 1) requestResetOtp() else submitNewPassword()
        }
    }

    private fun emailValue(): String = binding.etEmail.text?.toString()?.trim().orEmpty()

    private fun setBusy(busy: Boolean) {
        binding.progress.visible(busy)
        binding.btnSubmit.isEnabled = !busy
    }

    private fun requestResetOtp() {
        hideKeyboard()
        binding.tilEmail.error = null
        binding.tvError.visible(false)
        val email = emailValue()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.tilEmail.error = "Email chưa đúng định dạng"
            return
        }

        setBusy(true)
        lifecycleScope.launch {
            val res = container.ecoRepository.forgotPassword(email)
            setBusy(false)
            when (res) {
                is ApiResult.Success -> {
                    step = 2
                    binding.tilEmail.isEnabled = false
                    binding.groupReset.visible(true)
                    binding.tvTitle.text = "Đặt mật khẩu mới"
                    binding.tvSubtitle.text = "Nhập mã 6 số vừa gửi tới $email và mật khẩu mới."
                    binding.btnSubmit.text = "Đổi mật khẩu"
                    binding.etCode.requestFocus()
                }
                is ApiResult.Error -> {
                    binding.tvError.text = res.message
                    binding.tvError.visible(true)
                }
            }
        }
    }

    private fun submitNewPassword() {
        hideKeyboard()
        binding.tilCode.error = null
        binding.tilNewPassword.error = null
        binding.tvError.visible(false)

        val code = binding.etCode.text?.toString()?.trim().orEmpty()
        val newPass = binding.etNewPassword.text?.toString().orEmpty()
        if (code.length != 6) {
            binding.tilCode.error = "Mã gồm đúng 6 chữ số"
            return
        }
        if (newPass.length < 6) {
            binding.tilNewPassword.error = "Mật khẩu cần ít nhất 6 ký tự"
            return
        }

        setBusy(true)
        lifecycleScope.launch {
            val res = container.ecoRepository.resetPassword(emailValue(), code, newPass)
            setBusy(false)
            when (res) {
                is ApiResult.Success -> {
                    // Backend đã thu hồi toàn bộ phiên cũ sau khi đặt lại mật khẩu -> xoá session cục bộ để LoginActivity không tự nhảy vào màn chính với token cũ
                    container.sessionManager.clearSession()
                    toast(res.data.message)
                    startActivity(
                        Intent(this@ForgotPasswordActivity, LoginActivity::class.java)
                            .putExtra(LoginActivity.EXTRA_EMAIL, emailValue())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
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
