package com.kkazakov.externalkeyboardswitcher.ime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kkazakov.externalkeyboardswitcher.notifications.LayoutIndicator
import com.kkazakov.externalkeyboardswitcher.switching.ImeController

/** Keeps the optional indicator in sync with switches made outside this app. */
class InputMethodChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_INPUT_METHOD_CHANGED) return
        LayoutIndicator.refresh(context, ImeController.isHelperActive(context))
    }
}
