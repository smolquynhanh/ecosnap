package com.mobile.ecosnap.ui.user

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.hideKeyboard
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.toast
import com.mobile.ecosnap.core.ui.visible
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
        binding.btnSave.setDebouncedClickListener { saveChanges() }
    }

    private fun saveChanges() {
        hideKeyboard()
        binding.tilName.error = null
        binding.tilNew.error = null
        binding.tvError.visible(false)

        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val phone = binding.etPhone.text?.toString()?.trim().orEmpty()
        val currentPass = binding.etCurrent.text?.toString().orEmpty()
        val newPass = binding.etNew.text?.toString().orEmpty()

        if (name.isEmpty()) {
            binding.tilName.error = "Họ tên không được để trống"
            return
        }
        if (newPass.isNotEmpty() && newPass.length < 6) {
            binding.tilNew.error = "Mật khẩu mới cần ít nhất 6 ký tự"
            return
        }

        binding.btnSave.isEnabled = false
        binding.btnSave.text = "Đang lưu…"

        lifecycleScope.launch {
            val res = container.ecoRepository.updateProfile(
                fullName = name,
                phone = phone,
                currentPassword = currentPass.ifEmpty { null },
                newPassword = newPass.ifEmpty { null },
            )
            when (res) {
                is ApiResult.Success -> {
                    toast("Đã lưu thay đổi hồ sơ")
                    finish()
                }
                is ApiResult.Error -> {
                    binding.btnSave.isEnabled = true
                    binding.btnSave.text = "Lưu thay đổi"
                    binding.tvError.text = res.message
                    binding.tvError.visible(true)
                }
            }
        }
    }
}
