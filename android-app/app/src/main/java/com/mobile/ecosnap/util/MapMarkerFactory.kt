package com.mobile.ecosnap.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.mobile.ecosnap.R

/**
 * Tạo drawable cho marker trên bản đồ osmdroid:
 * - Marker đang chọn: badge pill xanh EcoSnap kèm khoảng cách + mũi tên trỏ xuống (giống video mẫu).
 * - Marker chưa chọn: chấm tròn xanh viền trắng gọn gàng.
 * - Marker vị trí người dùng: chấm GPS xanh dương có quầng sáng mờ.
 */
class MapMarkerFactory(private val context: Context) {

    private val selectedCache = LruCache<String, BitmapDrawable>(32)

    fun selectedMarkerDrawable(distanceKm: Double?): Drawable {
        val label = GeoUtils.formatDistance(distanceKm).ifEmpty { "EcoSnap" }
        selectedCache.get(label)?.let { return it }

        val view = LayoutInflater.from(context).inflate(R.layout.view_marker_selected, null, false)
        view.findViewById<TextView>(R.id.tvMarkerDistance).text = label

        val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(spec, spec)
        val width = view.measuredWidth.coerceAtLeast(1)
        val height = view.measuredHeight.coerceAtLeast(1)
        view.layout(0, 0, width, height)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)

        val drawable = BitmapDrawable(context.resources, bitmap)
        selectedCache.put(label, drawable)
        return drawable
    }

    fun unselectedMarkerDrawable(): Drawable? =
        ContextCompat.getDrawable(context, R.drawable.bg_marker_unselected_dot)

    fun userLocationDrawable(): Drawable? =
        ContextCompat.getDrawable(context, R.drawable.bg_user_location_dot)
}
