package com.mobile.ecosnap.core.util

import android.widget.ImageView
import com.bumptech.glide.Glide
import com.mobile.ecosnap.EcoSnapApp
import com.mobile.ecosnap.R

/**
 * Tải hình minh họa cây xanh từ máy chủ, kèm 8 VectorDrawable vẽ sẵn trong app làm ảnh mặc định / offline.
 */
object PlantArtHelper {

    fun localRes(codeOrUrl: String?): Int {
        val key = codeOrUrl?.lowercase().orEmpty()
        return when {
            key.contains("xuong_rong") -> R.drawable.plant_xuong_rong
            key.contains("luoi_ho") -> R.drawable.plant_luoi_ho
            key.contains("trau_ba") -> R.drawable.plant_trau_ba
            key.contains("kim_tien") || key.contains("kim_ngan") -> R.drawable.plant_kim_tien
            key.contains("lan_y") -> R.drawable.plant_lan_y
            key.contains("phat_tai") -> R.drawable.plant_phat_tai
            key.contains("cau_tieu_tram") -> R.drawable.plant_cau_tieu_tram
            else -> R.drawable.plant_sen_da
        }
    }

    fun load(view: ImageView, imageUrl: String?, plantCode: String? = null) {
        val fallback = localRes(imageUrl ?: plantCode)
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
