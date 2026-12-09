package com.mobile.ecosnap.ui.auth

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.hideKeyboard
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.toast
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.ActivityConfirmEmailBinding
import kotlinx.coroutines.launch

class ConfirmEmailActivity : BaseActivity<ActivityConfirmEmailBinding>(
    bindingInflater = ActivityConfirmEmailBinding::inflate,
    requireAuthentication = false,
) {
    private lateinit var email: String
    private var cooldownTimer: CountDownTimer? = null

    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)
        email = intent.getStringExtra(LoginActivity.EXTRA_EMAIL).orEmpty()
        binding.tvSubtitle.text = "Nhập mã 6 số đã gửi tới\n$email"

        binding.btnConfirm.setDebouncedClickListener { confirmOtp() }
        binding.btnResend.setDebouncedClickListener { resendOtp() }

        if (intent.getBooleanExtra(EXTRA_RESEND, false)) {
            resendOtp()
        } else {
            startCooldown()
        }
    }

    private fun confirmOtp() {
        hideKeyboard()
        val code = binding.etCode.text?.toString()?.trim().orEmpty()
        binding.tilCode.error = null
        binding.tvError.visible(false)

        if (code.length != 6) {
            binding.tilCode.error = "Mã gồm đúng 6 chữ số"
            return
        }

        binding.progress.visible(true)
        binding.btnConfirm.isEnabled = false

        lifecycleScope.launch {
            val res = container.ecoRepository.confirmEmail(email, code)
            binding.progress.visible(false)
            binding.btnConfirm.isEnabled = true
            when (res) {
                is ApiResult.Success -> {
                    toast(res.data.message)
                    startActivity(
                        Intent(this@ConfirmEmailActivity, LoginActivity::class.java)
                            .putExtra(LoginActivity.EXTRA_EMAIL, email)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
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

    private fun resendOtp() {
        lifecycleScope.launch {
            when (val res = container.ecoRepository.resendCode(email, "confirm")) {
                is ApiResult.Success -> {
                    toast("Đã gửi mã mới. Kiểm tra Email / console server / tab Email log.")
                    startCooldown()
                }
                is ApiResult.Error -> toast(res.message)
            }
        }
    }

    private fun startCooldown() {
        binding.btnResend.isEnabled = false
        cooldownTimer?.cancel()
        cooldownTimer = object : CountDownTimer(30_000L, 1_000L) {
            override fun onTick(ms: Long) {
                binding.btnResend.text = "Gửi lại mã sau ${ms / 1000}s"
            }
            override fun onFinish() {
                binding.btnResend.isEnabled = true
                binding.btnResend.text = "Gửi lại mã"
            }
        }.start()
    }

    override fun onDestroy() {
        cooldownTimer?.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESEND = "extra_resend"
    }
}
