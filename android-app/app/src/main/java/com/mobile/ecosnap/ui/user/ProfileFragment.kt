package com.mobile.ecosnap.ui.user

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.model.UserSummary
import com.mobile.ecosnap.core.theme.AppThemeMode
import com.mobile.ecosnap.core.theme.SeasonalThemeManager
import com.mobile.ecosnap.core.ui.performLogout
import com.mobile.ecosnap.core.ui.snack
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.ImageHelper
import com.mobile.ecosnap.databinding.FragmentProfileBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileFragment : Fragment() {
    private var _b: FragmentProfileBinding? = null
    private val b get() = _b!!

    private val container by lazy { requireContext().appContainer }

    private val pickAvatarLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { uploadAvatarUri(it) }
    }

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentProfileBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.ivAvatar.setOnClickListener {
            pickAvatarLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        b.rowCodes.setOnClickListener {
            startActivity(Intent(requireContext(), MyCodesActivity::class.java))
        }
        b.rowLeaderboard.setOnClickListener {
            startActivity(Intent(requireContext(), LeaderboardActivity::class.java))
        }
        b.rowEdit.setOnClickListener {
            startActivity(Intent(requireContext(), EditProfileActivity::class.java))
        }
        b.rowThemeSub.text = SeasonalThemeManager.modeDisplayLabel(requireContext())
        b.rowTheme.setOnClickListener { showThemePickerDialog() }
        b.rowLogout.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Đăng xuất?")
                .setMessage("Bạn có thể đăng nhập lại bất cứ lúc nào.")
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Đăng xuất") { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        container.ecoRepository.logout()
                        requireActivity().performLogout()
                    }
                }
                .show()
        }
        renderUser(container.sessionManager.currentUser.value)
    }

    override fun onResume() {
        super.onResume()
        b.rowThemeSub.text = SeasonalThemeManager.modeDisplayLabel(requireContext())
        refreshProfile()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden) refreshProfile()
    }

    private fun refreshProfile() {
        if (_b == null) return
        viewLifecycleOwner.lifecycleScope.launch {
            when (val res = container.ecoRepository.refreshMe()) {
                is ApiResult.Success -> _b?.let { renderUser(res.data) }
                is ApiResult.Error -> _b?.root?.snack(res.message)
            }
        }
    }

    private fun renderUser(u: UserSummary?) {
        if (_b == null || u == null) return
        b.tvName.text = u.displayName
        b.tvEmail.text = u.email
        b.tvRole.text = FormatUtil.roleLabel(u.role, u.staffRole)
        val avatarUrl = container.sessionManager.resolveAssetUrl(u.avatarUrl)
        if (avatarUrl == null) {
            b.ivAvatar.setImageDrawable(null)
            b.tvInitial.text = u.displayName.trim().split(" ").lastOrNull()?.take(1)?.uppercase() ?: "E"
        } else {
            b.tvInitial.text = ""
            Glide.with(b.ivAvatar).load(avatarUrl).circleCrop().into(b.ivAvatar)
        }
        b.tvPoints.text = FormatUtil.points(u.points)
        b.tvTotalScans.text = (u.totalScans ?: 0).toString()
    }

    private fun uploadAvatarUri(uri: Uri) {
        b.root.snack("Đang tải ảnh đại diện lên…")
        viewLifecycleOwner.lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) {
                val bmp = ImageHelper.loadBitmap(requireContext(), uri, 512) ?: return@withContext null
                ImageHelper.toJpegFile(requireContext(), bmp, "avatar_${System.currentTimeMillis()}.jpg")
            }
            if (file == null) {
                _b?.root?.snack("Không đọc được ảnh đã chọn.")
                return@launch
            }
            val res = container.ecoRepository.uploadAvatar(file)
            file.delete()
            when (res) {
                is ApiResult.Success -> {
                    _b?.let {
                        renderUser(res.data)
                        it.root.snack("Đã cập nhật ảnh đại diện!")
                    }
                }
                is ApiResult.Error -> _b?.root?.snack(res.message)
            }
        }
    }

    private fun showThemePickerDialog() {
        val ctx = requireContext()
        val modes = listOf(AppThemeMode.AUTO, AppThemeMode.CHRISTMAS, AppThemeMode.DEFAULT)
        val labels = arrayOf(
            "Tự động theo mùa (Noel 01/12–31/12, hết Noel tự về Mặc định)",
            "Giáng sinh (Noel)",
            "Mặc định (EcoSnap)",
        )
        val currentIdx = modes.indexOf(SeasonalThemeManager.getMode(ctx)).coerceAtLeast(0)
        var selectedIdx = currentIdx

        MaterialAlertDialogBuilder(ctx)
            .setTitle("Giao diện mùa lễ hội")
            .setSingleChoiceItems(labels, currentIdx) { _, which -> selectedIdx = which }
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Áp dụng") { _, _ ->
                val chosen = modes[selectedIdx]
                val previousTheme = SeasonalThemeManager.activeTheme(ctx)
                SeasonalThemeManager.setMode(ctx, chosen)
                b.rowThemeSub.text = SeasonalThemeManager.modeDisplayLabel(ctx)
                if (SeasonalThemeManager.activeTheme(ctx) != previousTheme) {
                    requireActivity().recreate()
                } else {
                    b.root.snack("Đã lưu chế độ: ${SeasonalThemeManager.modeDisplayLabel(ctx)}")
                }
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
