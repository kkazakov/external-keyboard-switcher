package com.kkazakov.externalkeyboardswitcher.bluetooth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.notifications.LayoutIndicator
import com.kkazakov.externalkeyboardswitcher.notifications.PromptNotifications
import com.kkazakov.externalkeyboardswitcher.switching.ImeController

/** Clears automatic-switch state that cannot survive a reboot. No IME switch is performed. */
class BootResetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        AppPrefs(context).setActiveBluetoothKeyboardAddress(null)
        PromptNotifications.cancelAll(context)
        LayoutIndicator.refresh(context, ImeController.isHelperActive(context))
    }
}
