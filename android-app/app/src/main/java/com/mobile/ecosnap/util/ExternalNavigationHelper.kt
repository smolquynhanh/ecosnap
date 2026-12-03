package com.mobile.ecosnap.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.data.model.CollectionPoint
import java.util.Locale

object ExternalNavigationHelper {

    fun confirmAndOpenGoogleMaps(context: Context, point: CollectionPoint) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.map_open_gmaps_title)
            .setMessage(context.getString(R.string.map_open_gmaps_message, point.name))
            .setNegativeButton(R.string.map_cancel, null)
            .setPositiveButton(R.string.map_open) { _, _ ->
                openGoogleMaps(context, point)
            }
            .show()
    }

    fun openGoogleMaps(context: Context, point: CollectionPoint) {
        val lat = String.format(Locale.US, "%.6f", point.latitude)
        val lng = String.format(Locale.US, "%.6f", point.longitude)
        val encodedLabel = Uri.encode(point.name)

        // Ưu tiên mở trực tiếp ứng dụng Google Maps tại ghim điểm thu gom.
        val gmapsIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("geo:$lat,$lng?q=$lat,$lng($encodedLabel)")
        ).apply {
            setPackage("com.google.android.apps.maps")
        }

        try {
            if (gmapsIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(gmapsIntent)
                return
            }
        } catch (_: ActivityNotFoundException) {
            // Tiếp tục fallback bên dưới
        }

        // Fallback: mở bất kỳ ứng dụng bản đồ nào hỗ trợ geo: hoặc trình duyệt Google Maps.
        val genericGeo = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("geo:$lat,$lng?q=$lat,$lng($encodedLabel)")
        )
        try {
            if (genericGeo.resolveActivity(context.packageManager) != null) {
                context.startActivity(genericGeo)
                return
            }
        } catch (_: ActivityNotFoundException) {
            // Tiếp tục fallback trình duyệt
        }

        val webMapsUrl = "https://www.google.com/maps/dir/?api=1&destination=$lat,$lng"
        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(webMapsUrl))
        try {
            context.startActivity(browserIntent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Không tìm thấy ứng dụng bản đồ để chỉ đường", Toast.LENGTH_SHORT).show()
        }
    }
}
