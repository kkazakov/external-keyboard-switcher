package com.kkazakov.externalkeyboardswitcher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SetupGuideContent(
    packageName: String,
    onCopy: (label: String, text: String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GuideBody(
            "Basic mode needs only the helper keyboard and permissions. Full automatic mode adds " +
                "a one-time ADB grant so the switch icon can toggle silently and Bluetooth " +
                "connect/disconnect can switch keyboards without a notification tap.",
        )

        GuideHeading("Basic mode vs full automatic")
        ComparisonTable()

        GuideHeading("Step 1 — Enable the helper keyboard")
        GuideBody(
            "Tap “Open keyboard settings” above, enable External Keyboard Switcher in Android's " +
                "On-screen keyboard / Manage keyboards screen, and return here. The helper cannot type or " +
                "remap keys until it is enabled. The Switch keyboard icon opens this settings page " +
                "only when the helper is not yet enabled.",
        )

        GuideHeading("Step 2 — Allow Bluetooth detection (Android 12+)")
        GuideBody(
            "Android 12 and newer require the Nearby devices (BLUETOOTH_CONNECT) permission to " +
                "read a connected keyboard's Bluetooth class and address. The app never scans for " +
                "devices, pairs anything, asks for location, or uses the network. Tap “Allow " +
                "Bluetooth detection” in the Bluetooth automatic switching section below. If the " +
                "dialog no longer appears, open App settings from there and grant Nearby devices.",
        )

        GuideHeading("Step 3 — Allow notifications (Android 13+, basic mode only)")
        GuideBody(
            "Without the ADB grant, Android does not let the app switch keyboards silently. " +
                "Instead it posts an actionable notification when a Bluetooth keyboard connects " +
                "or disconnects. Allow notifications to receive those prompts. Full automatic " +
                "mode switches silently and does not need them, though they can still remind you " +
                "to enable the helper keyboard.",
        )

        GuideHeading("Step 4 — Choose layouts and a switch key")
        GuideBody(
            "Set Layout 1 and Layout 2 below (and optionally a third layout), then choose a " +
                "Language-switch key preset. Layout cycling needs at least two layouts. " +
                "“Disabled” keeps Caps Lock normal; the other presets cycle layouts as described " +
                "in their helper text.",
        )

        GuideHeading("Quick Settings tile (optional)")
        GuideBullet(
            "Open the Quick Settings panel, enter edit mode (pencil or Edit tiles), and drag " +
                "“Switch keyboard” into your active tiles. Its tile label is “Keyboard”; the " +
                "subtitle shows Hardware helper, Phone keyboard, or Helper not enabled.",
        )
        GuideBullet(
            "Tap the tile to toggle like the Switch keyboard icon: silent direct switching " +
                "with the ADB grant, otherwise Android's system picker. On a locked device it " +
                "asks you to unlock before switching.",
        )

        GuideHeading("Step 5 — Optional: turn on full automatic one-tap switching")
        GuideBody(
            "Why: Android only lets a normal app open the system keyboard picker. Changing the " +
                "default keyboard silently from the Switch icon or a Bluetooth event requires the " +
                "WRITE_SECURE_SETTINGS permission. You grant it once to this app through ADB.",
        )
        GuideBody(
            "What it changes: the app uses this permission only to set the default keyboard and " +
                "clear the keyboard subtype. It needs no root, no helper service, and no network. " +
                "The grant normally survives reboots; rerun the command if an update or OEM policy " +
                "clears it. You can revoke it at any time (see Undo).",
        )
        GuideSmallTitle("Prepare the phone")
        GuideBullet(
            "Open Settings → About phone and tap Build number seven times to enable Developer " +
                "options (the exact menu name varies by manufacturer).",
        )
        GuideBullet("In Developer options, enable USB debugging.")
        GuideBullet(
            "Some manufacturers add a separate “USB debugging (Security settings)” switch that " +
                "must also be enabled before permission grants are accepted.",
        )
        GuideSmallTitle("Connect to a computer")
        GuideBullet(
            "Install Android SDK Platform-Tools (adb) on a Windows, macOS, or Linux computer.",
        )
        GuideBullet(
            "Connect the phone with a data-capable USB cable, accept the RSA debugging " +
                "authorization prompt on the phone, and confirm “adb devices” lists it.",
        )
        GuideSmallTitle("Run the grant once")
        GuideBody("No root or custom ROM is required on stock Android:")
        CommandBlock(
            command = "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS",
            copyLabel = "Copy grant command",
            onCopy = onCopy,
        )

        GuideSmallTitle("Wireless debugging (Android 11+)")
        GuideBody(
            "No USB cable? Enable Wireless debugging in Developer options, choose Pair device " +
                "with pairing code, and run the pairing command on the computer using the IP " +
                "address, port, and six-digit code shown on the phone:",
        )
        CommandBlock(
            command = "adb pair <phone-ip>:<pairing-port> <pairing-code>",
            copyLabel = "Copy pair command",
            onCopy = onCopy,
        )
        GuideBody("Then connect to the debugging port shown on the Wireless debugging screen:")
        CommandBlock(
            command = "adb connect <phone-ip>:<debug-port>",
            copyLabel = "Copy connect command",
            onCopy = onCopy,
        )
        GuideBody("Finally run the grant command from “Run the grant once” again.")

        GuideSmallTitle("Return and verify")
        GuideBullet(
            "Return to this app. The status is rechecked on resume, or tap “Recheck status”.",
        )
        GuideBullet(
            "Expected result: “Full automatic switching” shows On. The Switch keyboard icon now " +
                "toggles silently with a Toast, and Bluetooth connect/disconnect switches without " +
                "a prompt.",
        )
        GuideBullet(
            "If it still shows basic mode, confirm the command used this exact package name: " +
                packageName,
        )

        GuideSmallTitle("Undo")
        GuideBody("Revoke the permission with:")
        CommandBlock(
            command = "adb shell pm revoke $packageName android.permission.WRITE_SECURE_SETTINGS",
            copyLabel = "Copy revoke command",
            onCopy = onCopy,
        )
        GuideBody(
            "Uninstalling the app also removes it. After revocation the switch icon opens the " +
                "system picker again and Bluetooth events fall back to notification prompts.",
        )

        GuideSmallTitle("If it does not work")
        GuideBullet(
            "Device missing or unauthorized: accept the RSA prompt on the phone, use a " +
                "data-capable cable, change the USB mode, and rerun “adb devices”.",
        )
        GuideBullet(
            "adb not found: install Android SDK Platform-Tools and add its folder to PATH, or " +
                "run adb from that folder.",
        )
        GuideBullet(
            "Package not found: the phone is on a different user profile, the app is not " +
                "installed there, or the package ID above was mistyped.",
        )
        GuideBullet(
            "Grant refused: some OEM builds block this permission unless their vendor “USB " +
                "debugging (Security settings)” switch is enabled. If it is still refused, use " +
                "basic mode; there is no root, Shizuku, or third-party helper workaround in this app.",
        )
        GuideBullet(
            "Wireless debugging dropped: re-enable it, pair/connect again, and rerun the grant.",
        )
        GuideBullet(
            "Still in basic mode: tap “Recheck status”, verify the exact package name, then " +
                "revoke and grant again.",
        )

        GuideHeading("What works with limited permissions")
        GuideBullet(
            "No Bluetooth permission: automatic switching cannot detect keyboards. Manual " +
                "switching with the Switch icon still works.",
        )
        GuideBullet(
            "No notification permission and no ADB grant: connect/disconnect cannot show a " +
                "prompt, so automatic switching cannot act. Manual switching still works.",
        )
        GuideBullet(
            "No ADB grant: the Switch icon opens Android's picker. It never claims a silent toggle.",
        )

        GuideHeading("Known limits")
        GuideBullet(
            "Bluetooth and USB keyboards cannot be distinguished at the input layer. USB " +
                "support is incidental, not a feature, and USB keyboards are also remapped while " +
                "the helper is active.",
        )
        GuideBullet(
            "Automatic switching relies on Bluetooth ACL broadcasts and a keyboard Bluetooth " +
                "class. Some Bluetooth LE-only keyboards do not emit these; they still work " +
                "after selecting the helper with the Switch icon, but may not switch automatically.",
        )
        GuideBullet(
            "Android or an app may reserve a shortcut such as Ctrl+Space before the helper sees " +
                "it. Choose another preset if a chord does not cycle layouts.",
        )
        GuideBullet(
            "The helper has no on-screen keyboard. While it is active, use the Switch keyboard " +
                "icon to return to your phone keyboard if no hardware keyboard is connected.",
        )
        GuideBullet(
            "The Caps Lock preset repurposes Caps Lock for layout switching; Shift remains for " +
                "capitals. Caps Lock no longer toggles capitals while that preset is selected.",
        )
    }
}

@Composable
private fun ComparisonTable() {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            ComparisonRow("Feature", "Basic", "Full automatic", header = true)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            ComparisonRow("Switch icon", "System picker", "One tap + Toast")
            ComparisonRow("Keyboard connects", "Notification prompt", "Silent switch to helper")
            ComparisonRow("Keyboard disconnects", "Notification prompt", "Silent switch back")
            ComparisonRow("Setup", "Helper + permissions", "Also ADB grant + Bluetooth permission")
        }
    }
}

@Composable
private fun ComparisonRow(feature: String, basic: String, full: String, header: Boolean = false) {
    val style = MaterialTheme.typography.bodySmall
    val weight = if (header) FontWeight.SemiBold else FontWeight.Normal
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = androidx.compose.ui.Alignment.Top,
    ) {
        Text(feature, style = style, fontWeight = weight, modifier = Modifier.weight(1.05f))
        Spacer(Modifier.width(6.dp))
        Text(basic, style = style, fontWeight = weight, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(6.dp))
        Text(full, style = style, fontWeight = weight, modifier = Modifier.weight(1.25f))
    }
}

@Composable
private fun GuideHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun GuideSmallTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun GuideBody(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun GuideBullet(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.Top,
    ) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CommandBlock(
    command: String,
    copyLabel: String,
    onCopy: (label: String, text: String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp)) {
            SelectionContainer {
                Text(
                    text = command,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(2.dp))
            TextButton(
                onClick = { onCopy(copyLabel, command) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(copyLabel)
            }
        }
    }
}
