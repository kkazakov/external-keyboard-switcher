package com.kkazakov.externalkeyboardswitcher.tile

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.kkazakov.externalkeyboardswitcher.R
import com.kkazakov.externalkeyboardswitcher.SwitchActivity
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.notifications.PromptNotifications
import com.kkazakov.externalkeyboardswitcher.switching.ImeController
import com.kkazakov.externalkeyboardswitcher.switching.SwitchOutcome
import com.kkazakov.externalkeyboardswitcher.switching.SwitchTarget

/**
 * Quick Settings toggle mirroring the Switch keyboard launcher icon.
 * Direct switches happen in place; outcomes that need the system picker or
 * settings hand off to [SwitchActivity] so the panel collapses cleanly.
 */
class KeyboardSwitchTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        updateTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { handleClick() }
        } else {
            handleClick()
        }
    }

    private fun handleClick() {
        when (val outcome = ImeController.performSwitch(this, AppPrefs(this), SwitchTarget.TOGGLE)) {
            is SwitchOutcome.Switched -> {
                PromptNotifications.cancelAll(this)
                toast(switchedMessage(outcome))
                updateTile()
            }

            is SwitchOutcome.AlreadyActive -> {
                toast("Keyboard already active")
                updateTile()
            }

            else -> launchSwitchActivity()
        }
    }

    private fun switchedMessage(outcome: SwitchOutcome.Switched): String {
        val helper = ImeController.helperComponent(this)
        return if (ImeController.same(outcome.target, helper)) {
            "Hardware keyboard helper active"
        } else {
            "Phone keyboard active: ${outcome.label ?: "keyboard"}"
        }
    }

    private fun launchSwitchActivity() {
        // No target extra: SwitchActivity defaults to a toggle and handles
        // the picker/settings fallback and toast.
        val intent = Intent(this, SwitchActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                REQUEST_CODE_SWITCH,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val helperEnabled = ImeController.isHelperEnabled(this)
        val helperActive = helperEnabled && ImeController.isHelperActive(this)

        val state: Int
        val subtitle: String
        val stateDescription: String
        when {
            !helperEnabled -> {
                state = Tile.STATE_INACTIVE
                subtitle = getString(R.string.tile_subtitle_disabled)
                stateDescription = getString(R.string.tile_state_disabled)
            }

            helperActive -> {
                state = Tile.STATE_ACTIVE
                subtitle = getString(R.string.tile_subtitle_active)
                stateDescription = getString(R.string.tile_state_active)
            }

            else -> {
                state = Tile.STATE_INACTIVE
                subtitle = getString(R.string.tile_subtitle_phone)
                stateDescription = getString(R.string.tile_state_phone)
            }
        }

        tile.icon = Icon.createWithResource(this, R.drawable.ic_switch)
        tile.label = getString(R.string.tile_label)
        tile.state = state
        tile.subtitle = subtitle
        tile.contentDescription = getString(R.string.tile_content_description)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            tile.stateDescription = stateDescription
        }
        tile.updateTile()
    }

    private fun toast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val REQUEST_CODE_SWITCH = 1
    }
}
