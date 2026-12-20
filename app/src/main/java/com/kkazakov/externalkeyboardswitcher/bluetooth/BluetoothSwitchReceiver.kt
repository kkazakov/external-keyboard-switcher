package com.kkazakov.externalkeyboardswitcher.bluetooth

import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.notifications.PromptNotifications
import com.kkazakov.externalkeyboardswitcher.switching.ImeController
import com.kkazakov.externalkeyboardswitcher.switching.SwitchOutcome
import com.kkazakov.externalkeyboardswitcher.switching.SwitchTarget

/**
 * Best-effort automatic keyboard switching for Bluetooth keyboards whose
 * connection is reported through ACL broadcasts and a keyboard Bluetooth class.
 */
class BluetoothSwitchReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> handleConnected(context, intent)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> handleDisconnected(context, intent)
        }
    }

    private fun handleConnected(context: Context, intent: Intent) {
        val prefs = AppPrefs(context)
        if (!prefs.snapshot().autoSwitchBluetooth) return
        if (!ImeController.hasBluetoothConnectPermission(context)) return
        val device = intent.bluetoothDevice() ?: return
        if (!isKeyboardClass(device)) return
        val address = runCatching { device.address }.getOrNull()?.takeIf { it.isNotBlank() } ?: return

        prefs.setActiveBluetoothKeyboardAddress(address)
        PromptNotifications.cancelDisconnectPrompt(context)

        when (ImeController.performSwitch(context, prefs, SwitchTarget.HELPER)) {
            is SwitchOutcome.Switched, is SwitchOutcome.AlreadyActive -> {
                PromptNotifications.cancelAll(context)
            }

            SwitchOutcome.HelperNotEnabled -> {
                PromptNotifications.showEnableHelperPrompt(context)
            }

            is SwitchOutcome.DirectUnavailable, is SwitchOutcome.DirectFailed -> {
                PromptNotifications.showConnectPrompt(context)
            }

            SwitchOutcome.NoInternalIme -> Unit
        }
    }

    private fun handleDisconnected(context: Context, intent: Intent) {
        val prefs = AppPrefs(context)
        val snapshot = prefs.snapshot()
        if (!snapshot.autoSwitchBluetooth) return
        if (!ImeController.hasBluetoothConnectPermission(context)) return
        val device = intent.bluetoothDevice() ?: return
        val address = runCatching { device.address }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        if (snapshot.activeBluetoothKeyboardAddress != address) return

        prefs.setActiveBluetoothKeyboardAddress(null)
        PromptNotifications.cancelConnectPrompt(context)
        if (!ImeController.isHelperActive(context)) return

        when (ImeController.performSwitch(context, prefs, SwitchTarget.INTERNAL)) {
            is SwitchOutcome.Switched, is SwitchOutcome.AlreadyActive -> {
                PromptNotifications.cancelAll(context)
            }

            is SwitchOutcome.DirectUnavailable,
            is SwitchOutcome.DirectFailed,
            SwitchOutcome.NoInternalIme,
            -> {
                PromptNotifications.showDisconnectPrompt(context)
            }

            SwitchOutcome.HelperNotEnabled -> Unit
        }
    }

    private fun isKeyboardClass(device: BluetoothDevice): Boolean {
        val bluetoothClass = try {
            device.bluetoothClass
        } catch (_: SecurityException) {
            null
        } ?: return false
        if (bluetoothClass.majorDeviceClass != BluetoothClass.Device.Major.PERIPHERAL) return false
        val deviceClass = bluetoothClass.deviceClass
        return deviceClass == BluetoothClass.Device.PERIPHERAL_KEYBOARD ||
            deviceClass == BluetoothClass.Device.PERIPHERAL_KEYBOARD_POINTING
    }

    @Suppress("DEPRECATION")
    private fun Intent.bluetoothDevice(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
}
