package com.mobile.ecosnap.core.util

import android.widget.ImageView
import com.bumptech.glide.Glide
import com.mobile.ecosnap.EcoSnapApp
import com.mobile.ecosnap.R
import java.text.Normalizer

/**
 * Ảnh cây xanh.
 *
 * Ảnh thật (WebP, nguồn ghi trong PHOTO_CREDITS.md) được đóng gói sẵn trong app và ưu tiên dùng,
 * khớp theo mã/tên cây (VD "sen_da_nau", "Xương rồng mini"). Backend không bị thay đổi:
 * cây nào không có ảnh đóng gói (VD cây mới thêm) vẫn tải ảnh từ máy chủ, và dùng ảnh mặc định khi offline.
 */
object PlantArtHelper {

    private fun normalize(raw: String?): String =
        Normalizer.normalize(raw.orEmpty().lowercase(), Normalizer.Form.NFD)
            .replace("\\p{M}+".toRegex(), "")
            .replace('đ', 'd')
            .replace("[^a-z0-9]+".toRegex(), "_")

    /** Ảnh đóng gói khớp với mã/tên/URL cây, hoặc null nếu không có. */
    fun bundledRes(vararg keys: String?): Int? {
        for (raw in keys) {
            val key = normalize(raw)
            if (key.isEmpty()) continue
            val res = when {
                key.contains("xuong_rong") -> R.drawable.photo_xuong_rong
                key.contains("luoi_ho") -> R.drawable.photo_luoi_ho
                key.contains("trau_ba") -> R.drawable.photo_trau_ba
                key.contains("kim_tien") || key.contains("kim_ngan") -> R.drawable.photo_kim_tien
                key.contains("lan_y") -> R.drawable.photo_lan_y
                key.contains("phat_tai") -> R.drawable.photo_phat_tai
                key.contains("cau_tieu_tram") -> R.drawable.photo_cau_tieu_tram
                key.contains("sen_da") -> R.drawable.photo_sen_da
                else -> null
            }
            if (res != null) return res
        }
        return null
    }

    fun localRes(codeOrUrl: String?): Int = bundledRes(codeOrUrl) ?: R.drawable.photo_sen_da

    fun load(view: ImageView, imageUrl: String?, plantCode: String? = null) {
        val bundled = bundledRes(plantCode, imageUrl)
        if (bundled != null) {
            Glide.with(view).clear(view)
            view.setImageResource(bundled)
            return
        }
        val fallback = localRes(null)
        val app = view.context.applicationContext as? EcoSnapApp
        val resolved = app?.container?.sessionManager?.resolveAssetUrl(imageUrl)
        if (resolved.isNullOrBlank()) {
            view.setImageResource(fallback)
        } else {
            Glide.with(view)
                .load(resolved)
                .placeholder(fallback)
                .error(fallback)
                .centerCrop()
                .into(view)
        }
    }
}
