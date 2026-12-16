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
import com.mobile.ecosnap.databinding.ActivityEditProfileBinding
import kotlinx.coroutines.launch

class EditProfileActivity : BaseActivity<ActivityEditProfileBinding>(
    bindingInflater = ActivityEditProfileBinding::inflate,
    requireAuthentication = true,
) {
    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)
        container.sessionManager.currentUser.value?.let { u ->
            binding.etName.setText(u.displayName)
            binding.etPhone.setText(u.phone.orEmpty())
            binding.etEmail.setText(u.email)
        }

        binding.etName.doAfterTextChanged { binding.tilName.error = null }
        binding.etPhone.doAfterTextChanged { binding.tilPhone.error = null }
        binding.etEmail.doAfterTextChanged { binding.tilEmail.error = null }

        binding.rowChangePassword.setDebouncedClickListener {
            startActivity(Intent(this, ChangePasswordActivity::class.java))
        }
        binding.btnSave.setDebouncedClickListener { saveChanges() }
    }

    private fun saveChanges() {
        hideKeyboard()
        binding.tilName.error = null
        binding.tilPhone.error = null
        binding.tilEmail.error = null
        binding.tvError.visible(false)

        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val phone = binding.etPhone.text?.toString()?.trim().orEmpty()
        val email = binding.etEmail.text?.toString()?.trim().orEmpty()

        if (name.isEmpty()) {
            binding.tilName.error = "Họ tên không được để trống"
            return
        }
        Validators.validateFullName(name)?.let { err ->
            binding.tilName.error = err
            return
        }
        if (phone.length > 20) {
            binding.tilPhone.error = "Số điện thoại tối đa 20 ký tự"
            return
        }
        Validators.validateEmail(email)?.let { err ->
            binding.tilEmail.error = err
            return
        }

        binding.btnSave.isEnabled = false
        binding.btnSave.text = "Đang lưu…"

        lifecycleScope.launch {
            val res = container.ecoRepository.updateProfile(
                fullName = name,
                phone = phone,
                email = email.lowercase(),
            )
            when (res) {
                is ApiResult.Success -> {
                    toast("Đã lưu thay đổi hồ sơ")
                    finish()
                }
                is ApiResult.Error -> {
                    binding.btnSave.isEnabled = true
                    binding.btnSave.text = "Lưu thay đổi"
                    if (res.code == "EMAIL_EXISTS") {
                        binding.tilEmail.error = res.message
                    } else {
                        binding.tvError.text = res.message
                        binding.tvError.visible(true)
                    }
                }
            }
        }
    }
}
