package com.kkazakov.externalkeyboardswitcher

import android.app.Activity
import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.notifications.PromptNotifications
import com.kkazakov.externalkeyboardswitcher.switching.ImeController
import com.kkazakov.externalkeyboardswitcher.switching.SwitchOutcome
import com.kkazakov.externalkeyboardswitcher.switching.SwitchTarget

/**
 * Invisible launcher/notification entry. Switches the active keyboard and
 * finishes immediately. UI is limited to a Toast, except that Android's system
 * keyboard picker is shown when the one-tap permission is unavailable.
 */
class SwitchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            return
        }

        val target = when (intent?.getStringExtra(EXTRA_TARGET)) {
            TARGET_HELPER -> SwitchTarget.HELPER
            TARGET_INTERNAL -> SwitchTarget.INTERNAL
            else -> SwitchTarget.TOGGLE
        }
        val outcome = ImeController.performSwitch(this, AppPrefs(this), target)
        PromptNotifications.cancelAll(this)

        when (outcome) {
            is SwitchOutcome.Switched -> {
                val helper = ImeController.helperComponent(this)
                val text = if (ImeController.same(outcome.target, helper)) {
                    "Hardware keyboard helper active"
                } else {
                    "Phone keyboard active: ${outcome.label ?: "keyboard"}"
                }
                toast(text)
            }

            is SwitchOutcome.AlreadyActive -> {
                toast("Keyboard already active")
            }

            is SwitchOutcome.DirectUnavailable, is SwitchOutcome.DirectFailed -> {
                val imm = getSystemService(InputMethodManager::class.java)
                imm?.showInputMethodPicker()
                toast("Choose a keyboard")
            }

            SwitchOutcome.HelperNotEnabled -> {
                toast("Enable the helper keyboard first")
                ImeController.openInputMethodSettings(this)
            }

            SwitchOutcome.NoInternalIme -> {
                toast("Enable another keyboard first")
                ImeController.openInputMethodSettings(this)
            }
        }
        finish()
    }

    private fun toast(text: String) {
        Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val ACTION_SWITCH_TARGET = "com.kkazakov.externalkeyboardswitcher.action.SWITCH_TARGET"
        const val EXTRA_TARGET = "switch_target"
        const val TARGET_HELPER = "helper"
        const val TARGET_INTERNAL = "internal"
    }
}
