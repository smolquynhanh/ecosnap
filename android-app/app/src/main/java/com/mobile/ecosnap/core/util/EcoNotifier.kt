package com.mobile.ecosnap.core.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mobile.ecosnap.R
import com.mobile.ecosnap.ui.user.QrActivity

/**
 * Tạo thông báo hệ thống khi khách hàng đổi cây xanh thành công.
 */
object EcoNotifier {
    private const val CHANNEL_ID = "ecosnap_redemptions"

    fun notifyRedemptionCreated(context: Context, code: String, plantName: String, expiryDate: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openIntent = Intent(context, QrActivity::class.java).putExtra(QrActivity.EXTRA_CODE, code)
        val pi = PendingIntent.getActivity(
            context,
            code.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_local_florist)
            .setContentTitle("Đã tạo mã đổi cây \"$plantName\"")
            .setContentText("Mã $code có hiệu lực đến $expiryDate. Chạm để mở QR.")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(code.hashCode(), notif)
        }
    }
}
