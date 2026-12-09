package com.mobile.ecosnap.ui.auth

import android.content.Intent
import android.os.Bundle
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.databinding.ActivityWelcomeBinding
import com.mobile.ecosnap.databinding.ItemFeatureBinding

class WelcomeActivity : BaseActivity<ActivityWelcomeBinding>(
    bindingInflater = ActivityWelcomeBinding::inflate,
    requireAuthentication = false,
) {
    override fun setupViews(savedInstanceState: Bundle?) {
        listOf(
            R.drawable.ic_photo_camera to "Chụp ảnh, AI gợi ý loại rác và cách xử lý",
            R.drawable.ic_eco to "Cộng Điểm Xanh mỗi lần phân loại đúng",
            R.drawable.ic_local_florist to "Đổi điểm lấy cây thật bằng mã QR & hợp đồng đối chiếu",
        ).forEach { (icon, text) ->
            val f = ItemFeatureBinding.inflate(layoutInflater, binding.features, true)
            f.ivIcon.setImageResource(icon)
            f.tvText.text = text
        }

        binding.btnStart.setDebouncedClickListener { navigateNext(RegisterActivity::class.java) }
        binding.btnLogin.setDebouncedClickListener { navigateNext(LoginActivity::class.java) }
    }

    private fun navigateNext(target: Class<*>) {
        container.sessionManager.markWelcomeSeen()
        startActivity(
            Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        if (target != LoginActivity::class.java) {
            startActivity(Intent(this, target))
        }
        finish()
    }
}
