package com.mobile.ecosnap.core.theme

import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

/** Hộp thoại chọn giao diện mùa lễ hội; dùng chung cho mọi vai trò. */
fun Fragment.showThemePickerDialog(onSaved: () -> Unit = {}) {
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
            val previousTheme = SeasonalThemeManager.activeTheme(ctx)
            SeasonalThemeManager.setMode(ctx, modes[selectedIdx])
            onSaved()
            if (SeasonalThemeManager.activeTheme(ctx) != previousTheme) {
                requireActivity().recreate()
            } else {
                view?.let {
                    Snackbar.make(it, "Đã lưu chế độ: ${SeasonalThemeManager.modeDisplayLabel(ctx)}", Snackbar.LENGTH_SHORT).show()
                }
            }
        }
        .show()
}
