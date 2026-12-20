package com.kkazakov.externalkeyboardswitcher.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.kkazakov.externalkeyboardswitcher.R
import com.kkazakov.externalkeyboardswitcher.SettingsActivity
import com.kkazakov.externalkeyboardswitcher.SwitchActivity

object PromptNotifications {
    const val CHANNEL_ID = "bt_keyboard_switching"

    private const val ID_CONNECT_PROMPT = 1001
    private const val ID_DISCONNECT_PROMPT = 1002
    private const val ID_ENABLE_HELPER = 1003

    private const val REQ_HELPER = 2001
    private const val REQ_INTERNAL = 2002
    private const val REQ_SETTINGS = 2003

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled()
    }

    fun showConnectPrompt(context: Context): Boolean {
        cancelDisconnectPrompt(context)
        val intent = Intent(context, SwitchActivity::class.java)
            .setAction(SwitchActivity.ACTION_SWITCH_TARGET)
            .putExtra(SwitchActivity.EXTRA_TARGET, SwitchActivity.TARGET_HELPER)
        return post(
            context = context,
            id = ID_CONNECT_PROMPT,
            title = "Bluetooth keyboard connected",
            text = "Tap to switch to the hardware keyboard helper.",
            contentIntent = pendingIntent(context, REQ_HELPER, intent),
        )
    }

    fun showDisconnectPrompt(context: Context): Boolean {
        cancelConnectPrompt(context)
        val intent = Intent(context, SwitchActivity::class.java)
            .setAction(SwitchActivity.ACTION_SWITCH_TARGET)
            .putExtra(SwitchActivity.EXTRA_TARGET, SwitchActivity.TARGET_INTERNAL)
        return post(
            context = context,
            id = ID_DISCONNECT_PROMPT,
            title = "Bluetooth keyboard disconnected",
            text = "Tap to switch back to your phone keyboard.",
            contentIntent = pendingIntent(context, REQ_INTERNAL, intent),
        )
    }

    fun showEnableHelperPrompt(context: Context): Boolean {
        cancelSwitchPrompts(context)
        val intent = Intent(context, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return post(
            context = context,
            id = ID_ENABLE_HELPER,
            title = "Bluetooth keyboard connected",
            text = "Enable the helper keyboard in Settings to switch automatically.",
            contentIntent = pendingIntent(context, REQ_SETTINGS, intent),
        )
    }

    fun cancelConnectPrompt(context: Context) {
        manager(context)?.cancel(ID_CONNECT_PROMPT)
    }

    fun cancelDisconnectPrompt(context: Context) {
        manager(context)?.cancel(ID_DISCONNECT_PROMPT)
    }

    fun cancelSwitchPrompts(context: Context) {
        val manager = manager(context) ?: return
        manager.cancel(ID_CONNECT_PROMPT)
        manager.cancel(ID_DISCONNECT_PROMPT)
    }

    fun cancelAll(context: Context) {
        val manager = manager(context) ?: return
        manager.cancel(ID_CONNECT_PROMPT)
        manager.cancel(ID_DISCONNECT_PROMPT)
        manager.cancel(ID_ENABLE_HELPER)
    }

    private fun manager(context: Context): NotificationManager? =
        context.getSystemService(NotificationManager::class.java)

    private fun pendingIntent(context: Context, requestCode: Int, intent: Intent): PendingIntent {
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun post(
        context: Context,
        id: Int,
        title: String,
        text: String,
        contentIntent: PendingIntent,
    ): Boolean {
        if (!canPost(context)) return false
        val manager = manager(context) ?: return false
        ensureChannel(manager)
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_switch)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setShowWhen(false)
            .build()
        return try {
            manager.notify(id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun ensureChannel(manager: NotificationManager) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Bluetooth keyboard switching",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Prompts to switch keyboards when a Bluetooth keyboard connects or disconnects."
        }
        manager.createNotificationChannel(channel)
    }
}
