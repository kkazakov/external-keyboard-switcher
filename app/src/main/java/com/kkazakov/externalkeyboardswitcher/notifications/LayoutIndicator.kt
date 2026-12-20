package com.kkazakov.externalkeyboardswitcher.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import com.kkazakov.externalkeyboardswitcher.SettingsActivity
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.data.LayoutCatalog

/** Optional status-bar indicator for the active hardware keyboard layout. */
object LayoutIndicator {
    private const val CHANNEL_ID = "active_layout_indicator"
    private const val NOTIFICATION_ID = 1004
    private const val REQUEST_SETTINGS = 3001

    /**
     * Shows the indicator only when the preference is enabled and the helper
     * IME is the current input method. Any other state removes it.
     */
    fun refresh(context: Context, helperActive: Boolean) {
        val appContext = context.applicationContext
        val snapshot = AppPrefs(appContext).snapshot()
        if (!snapshot.showLayoutIndicator || !helperActive) {
            cancel(appContext)
            return
        }
        if (!PromptNotifications.canPost(appContext)) {
            cancel(appContext)
            return
        }

        val active = snapshot.activeLayouts().getOrNull(snapshot.activeIndex())
        val layoutId = active?.layoutId ?: LayoutCatalog.defaultId
        post(appContext, LayoutCatalog.statusCode(layoutId), LayoutCatalog.label(layoutId))
    }

    fun hide(context: Context) {
        cancel(context.applicationContext)
    }

    private fun post(context: Context, code: String, label: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager)
        val settingsIntent = Intent(context, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val contentIntent = PendingIntent.getActivity(
            context,
            REQUEST_SETTINGS,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(Icon.createWithBitmap(layoutIcon(code)))
            .setContentTitle("Active layout: $code")
            .setContentText("$label — tap to open settings")
            .setStyle(Notification.BigTextStyle().bigText("$label\nTap to open settings."))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .setShowWhen(false)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notification access can be revoked while the helper is active.
        }
    }

    private fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(manager: NotificationManager) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Active layout indicator",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows the active hardware keyboard layout in the status bar."
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /** A transparent, white two-letter bitmap suitable for a notification small icon. */
    private fun layoutIcon(code: String): Bitmap {
        val size = 64
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metrics = paint.fontMetrics
        val x = (size - paint.measureText(code)) / 2f
        val baseline = (size - metrics.ascent - metrics.descent) / 2f
        canvas.drawText(code, x, baseline, paint)
        return bitmap
    }
}
