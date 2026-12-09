package com.mobile.ecosnap.core.ui

import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.model.ApiResult
import kotlinx.coroutines.launch

/**
 * Gọi API an toàn trong vòng đời View của Fragment, tự bỏ qua callback nếu View đã bị huỷ.
 * Dùng chung cho mọi tab Partner / Admin để không lặp lại `when (res) { Success / Error }`.
 */
fun <T> Fragment.launchApi(
    call: suspend () -> ApiResult<T>,
    onError: (ApiResult.Error) -> Unit = { err -> view?.showEcoSnackbar(err.message, isError = true) },
    onSuccess: (T) -> Unit,
) {
    if (view == null) return
    viewLifecycleOwner.lifecycleScope.launch {
        val res = call()
        if (view == null) return@launch
        when (res) {
            is ApiResult.Success -> onSuccess(res.data)
            is ApiResult.Error -> onError(res)
        }
    }
}

/** Hộp thoại xác nhận chuẩn (Huỷ / Đồng ý) dùng chung. */
fun Fragment.confirmDialog(
    title: String,
    message: String? = null,
    positive: String = "Đồng ý",
    onYes: () -> Unit,
) {
    MaterialAlertDialogBuilder(requireContext())
        .setTitle(title)
        .apply { message?.let { setMessage(it) } }
        .setNegativeButton("Huỷ", null)
        .setPositiveButton(positive) { _, _ -> onYes() }
        .show()
}

/** Đăng xuất có xác nhận, thu hồi phiên trên server rồi quay về màn đăng nhập. */
fun Fragment.confirmLogout() {
    confirmDialog("Đăng xuất?", "Bạn có thể đăng nhập lại bất cứ lúc nào.", "Đăng xuất") {
        viewLifecycleOwner.lifecycleScope.launch {
            requireContext().appContainer.ecoRepository.logout()
            requireActivity().performLogout()
        }
    }
}

/** Chữ cái đại diện (avatar chữ) từ họ tên. */
fun initialOf(name: String?): String =
    name?.trim()?.split(" ")?.lastOrNull()?.take(1)?.uppercase()?.ifEmpty { "?" } ?: "?"
