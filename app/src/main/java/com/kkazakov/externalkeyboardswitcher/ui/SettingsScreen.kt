package com.kkazakov.externalkeyboardswitcher.ui

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.data.LayoutCatalog
import com.kkazakov.externalkeyboardswitcher.data.PrefsSnapshot
import com.kkazakov.externalkeyboardswitcher.data.SwitchPreset
import com.kkazakov.externalkeyboardswitcher.notifications.LayoutIndicator
import com.kkazakov.externalkeyboardswitcher.notifications.PromptNotifications
import com.kkazakov.externalkeyboardswitcher.switching.ImeController

private data class RuntimeStatus(
    val helperEnabled: Boolean,
    val helperActive: Boolean,
    val currentImeLabel: String?,
    val directPermission: Boolean,
    val bluetoothPermission: Boolean,
    val notificationsPermission: Boolean,
    val notificationsEnabled: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(resumeTick: Int) {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }
    var snapshot by remember { mutableStateOf(prefs.snapshot()) }
    var localTick by remember { mutableIntStateOf(0) }
    var bluetoothDenied by rememberSaveable { mutableStateOf(false) }
    var notificationsDenied by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            snapshot = prefs.snapshot()
        }
        prefs.registerListener(listener)
        onDispose { prefs.unregisterListener(listener) }
    }

    val status = remember(snapshot, resumeTick, localTick) { readRuntime(context, snapshot) }
    val refresh: () -> Unit = { localTick++ }

    LaunchedEffect(
        snapshot.showLayoutIndicator,
        snapshot.activeSlot,
        snapshot.slot1,
        snapshot.slot2,
        snapshot.slot3,
        snapshot.thirdEnabled,
        status.helperActive,
        status.notificationsPermission,
        status.notificationsEnabled,
    ) {
        LayoutIndicator.refresh(context, status.helperActive)
    }

    val bluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) bluetoothDenied = true
        localTick++
    }
    val notificationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) notificationsDenied = true
        localTick++
    }

    // 0 = automatic (expanded until full setup is ready), 1 = expanded, 2 = collapsed.
    var guideMode by rememberSaveable { mutableIntStateOf(0) }
    val fullyReady = status.helperEnabled && status.directPermission &&
        status.bluetoothPermission && snapshot.activeLayouts().size >= 2
    val guideExpanded = when (guideMode) {
        1 -> true
        2 -> false
        else -> !fullyReady
    }
    val setGuideExpanded: (Boolean) -> Unit = { expanded -> guideMode = if (expanded) 1 else 2 }

    var pickerSlot by remember { mutableStateOf<Int?>(null) }
    var presetDialog by remember { mutableStateOf(false) }

    val onCopy: (String, String) -> Unit = { label, text ->
        copyToClipboard(context, label, text)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(title = { Text("Keyboard Switcher") })
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                StatusCard(
                    snapshot = snapshot,
                    status = status,
                    onRefresh = refresh,
                )
            }
            item {
                GuideCard(
                    fullyReady = fullyReady,
                    expanded = guideExpanded,
                    onToggle = { setGuideExpanded(!guideExpanded) },
                    packageName = context.packageName,
                    onCopy = onCopy,
                )
            }
            item {
                BluetoothCard(
                    snapshot = snapshot,
                    status = status,
                    bluetoothDenied = bluetoothDenied,
                    notificationsDenied = notificationsDenied,
                    onAutoSwitchChanged = { enabled ->
                        snapshot = prefs.setAutoSwitchBluetooth(enabled)
                        if (!enabled) PromptNotifications.cancelAll(context)
                    },
                    onRequestBluetooth = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            bluetoothLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    },
                    onRequestNotifications = {
                        notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    onOpenAppSettings = { openAppDetails(context) },
                    onOpenNotificationSettings = { openNotificationSettings(context) },
                    onOpenGuide = { setGuideExpanded(true) },
                )
            }
            item {
                LayoutIndicatorCard(
                    snapshot = snapshot,
                    status = status,
                    notificationsDenied = notificationsDenied,
                    onChanged = { enabled -> snapshot = prefs.setShowLayoutIndicator(enabled) },
                    onRequestNotifications = {
                        notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    onOpenNotificationSettings = { openNotificationSettings(context) },
                )
            }
            item {
                LayoutsCard(
                    snapshot = snapshot,
                    onSlotClick = { slot -> pickerSlot = slot },
                    onThirdChanged = { checked -> snapshot = prefs.setThirdEnabled(checked) },
                )
            }
            item {
                SwitchKeyCard(
                    snapshot = snapshot,
                    onChoosePreset = { presetDialog = true },
                )
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    pickerSlot?.let { slot ->
        val usedElsewhere = snapshot.activeLayouts()
            .filter { it.slot != slot }
            .map { it.layoutId }
            .toSet()
        val currentId = when (slot) {
            1 -> snapshot.slot1
            2 -> snapshot.slot2
            else -> snapshot.slot3
        }
        val options = buildList<Pair<String?, String>> {
            if (slot != 1) add(null to "Not set")
            LayoutCatalog.specs.filter { it.id !in usedElsewhere }.forEach { add(it.id to it.label) }
        }
        AlertDialog(
            onDismissRequest = { pickerSlot = null },
            title = { Text("Layout $slot") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEach { (id, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    snapshot = prefs.setSlot(slot, id)
                                    pickerSlot = null
                                }
                                .heightIn(min = 52.dp)
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = currentId == id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                                if (id != null) {
                                    Text(
                                        LayoutCatalog.spec(id)?.summary ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickerSlot = null }) { Text("Close") }
            },
        )
    }

    if (presetDialog) {
        AlertDialog(
            onDismissRequest = { presetDialog = false },
            title = { Text("Language-switch key") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SwitchPreset.entries.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    snapshot = prefs.setSwitchPreset(preset)
                                    presetDialog = false
                                }
                                .heightIn(min = 52.dp)
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = snapshot.switchPreset == preset, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(preset.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    presetHelp(preset),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { presetDialog = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun StatusCard(
    snapshot: PrefsSnapshot,
    status: RuntimeStatus,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    SectionCard("Setup & status") {
        StatusRow(
            "Helper keyboard",
            when {
                status.helperActive -> "Active"
                status.helperEnabled -> "Enabled, not selected"
                else -> "Not enabled"
            },
        )
        StatusRow("Active keyboard", status.currentImeLabel ?: "None")
        StatusRow(
            "One-tap & automatic switching",
            if (status.directPermission) "On — ADB grant active" else "Off — basic mode",
        )
        StatusRow(
            "Bluetooth detection",
            when {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> "Allowed at install (Android 10–11)"
                status.bluetoothPermission -> "Granted"
                else -> "Permission missing"
            },
        )
        StatusRow(
            "Notifications",
            when {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> "Allowed automatically"
                !status.notificationsPermission -> "Permission missing"
                !status.notificationsEnabled -> "Blocked in system settings"
                status.directPermission && status.helperEnabled -> "Not needed (full automatic)"
                else -> "Allowed"
            },
        )
        val layouts = snapshot.activeLayouts()
        StatusRow(
            "Layouts",
            "${layouts.size} configured — " +
                if (layouts.size >= 2) "switching ready" else "add Layout 2",
        )

        Button(
            onClick = { openImeSettings(context) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) { Text("Open keyboard settings") }
        OutlinedButton(
            onClick = { openKeyboardPicker(context) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) { Text("Open keyboard picker") }
        TextButton(
            onClick = onRefresh,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Recheck status") }

        Text(
            "No on-screen keyboard appears while the helper is active. Use the Switch keyboard icon to return to your phone keyboard.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GuideCard(
    fullyReady: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    packageName: String,
    onCopy: (label: String, text: String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onToggle)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Setup guide", style = MaterialTheme.typography.titleLarge)
                    Text(
                        when {
                            expanded -> "Follow the steps in order. Copy buttons include this app's package ID."
                            fullyReady -> "Full automatic switching is active. Open to review commands and troubleshooting."
                            else -> "Setup is not complete. Open for step-by-step basic and full automatic instructions."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (expanded) "Hide" else "Show",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (expanded) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                SetupGuideContent(packageName = packageName, onCopy = onCopy)
            }
        }
    }
}

@Composable
private fun BluetoothCard(
    snapshot: PrefsSnapshot,
    status: RuntimeStatus,
    bluetoothDenied: Boolean,
    notificationsDenied: Boolean,
    onAutoSwitchChanged: (Boolean) -> Unit,
    onRequestBluetooth: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenGuide: () -> Unit,
) {
    SectionCard("Bluetooth automatic switching") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = snapshot.autoSwitchBluetooth,
                    role = Role.Switch,
                    onValueChange = onAutoSwitchChanged,
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Switch automatically with Bluetooth keyboard",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "Default on. Connect switches to the helper; disconnect restores the phone keyboard.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = snapshot.autoSwitchBluetooth, onCheckedChange = null)
        }

        if (!snapshot.autoSwitchBluetooth) {
            Text(
                "Automatic switching is off. The Switch keyboard icon still works manually.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }

        val bluetoothMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !status.bluetoothPermission
        if (bluetoothMissing) {
            PermissionBlock(
                text = "Android 12+ needs Nearby devices permission to read Bluetooth keyboard " +
                    "connection reports. The app never scans, pairs, or requests location.",
                buttonLabel = "Allow Bluetooth detection",
                denied = bluetoothDenied,
                onRequest = onRequestBluetooth,
                onOpenSettings = onOpenAppSettings,
            )
        }

        val notificationsNeeded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !status.notificationsPermission &&
            (!status.directPermission || !status.helperEnabled)
        if (notificationsNeeded) {
            PermissionBlock(
                text = "Allow notifications for Bluetooth switch prompts and setup notices. " +
                    "Full automatic switching is silent and does not need them.",
                buttonLabel = "Allow notifications",
                denied = notificationsDenied,
                onRequest = onRequestNotifications,
                onOpenSettings = onOpenNotificationSettings,
            )
        }

        if (!status.helperEnabled) {
            Text(
                "The helper keyboard is not enabled yet. Automatic switching cannot select a disabled keyboard.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (status.directPermission) {
            Text(
                "Full automatic mode: connection and disconnection switch silently while this setting is on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                "Basic mode: connect/disconnect posts a notification prompt. Grant the optional ADB " +
                    "permission to switch silently.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = onOpenGuide,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Open setup guide") }
        }

        Text(
            "Pairing and connection stay in Android Bluetooth settings. Best effort: some Bluetooth " +
                "LE-only keyboards do not emit the broadcasts this app can observe, so they may not " +
                "trigger automatic switching. The Switch keyboard icon always works.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermissionBlock(
    text: String,
    buttonLabel: String,
    denied: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilledTonalButton(
            onClick = onRequest,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(buttonLabel) }
        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Open App settings") }
        if (denied) {
            Text(
                "Permission was not granted. You can enable it from App settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun LayoutIndicatorCard(
    snapshot: PrefsSnapshot,
    status: RuntimeStatus,
    notificationsDenied: Boolean,
    onChanged: (Boolean) -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
) {
    SectionCard("Layout indicator") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = snapshot.showLayoutIndicator,
                    role = Role.Switch,
                    onValueChange = onChanged,
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Show active layout in status bar",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "Off by default. Shows en, bg, de, fr, ru, or uk only while the helper keyboard is active.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = snapshot.showLayoutIndicator, onCheckedChange = null)
        }

        if (snapshot.showLayoutIndicator) {
            val canRequest = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !status.notificationsPermission
            val notificationsMissing = !status.notificationsPermission || !status.notificationsEnabled
            if (notificationsMissing) {
                Text(
                    "Notification access is required to show the status-bar icon.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(
                    onClick = if (canRequest) onRequestNotifications else onOpenNotificationSettings,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (canRequest) "Allow notifications" else "Open notification settings")
                }
                if (notificationsDenied) {
                    Text(
                        "Permission was not granted. You can enable it from App settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else {
                Text(
                    "Visible only while External Keyboard Switcher is the active keyboard.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LayoutsCard(
    snapshot: PrefsSnapshot,
    onSlotClick: (Int) -> Unit,
    onThirdChanged: (Boolean) -> Unit,
) {
    SectionCard("Hardware keyboard layouts") {
        SlotRow("Layout 1", LayoutCatalog.label(snapshot.slot1), onClick = { onSlotClick(1) })
        SlotRow(
            "Layout 2",
            snapshot.slot2?.let(LayoutCatalog::label) ?: "Not set",
            onClick = { onSlotClick(2) },
        )

        val thirdAvailable = snapshot.slot2 != null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = snapshot.thirdEnabled,
                    enabled = thirdAvailable,
                    role = Role.Switch,
                    onValueChange = onThirdChanged,
                )
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Use a third layout",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (thirdAvailable) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                )
                Text(
                    if (thirdAvailable) "Cycle through three layouts." else "Set Layout 2 first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = snapshot.thirdEnabled, onCheckedChange = null, enabled = thirdAvailable)
        }

        if (snapshot.thirdEnabled) {
            SlotRow(
                "Layout 3",
                snapshot.slot3?.let(LayoutCatalog::label) ?: "Not set",
                onClick = { onSlotClick(3) },
            )
        }

        val active = snapshot.activeLayouts()
            .firstOrNull { it.slot == snapshot.activeSlot }
            ?: snapshot.activeLayouts().firstOrNull()
        Text(
            "Active now: ${active?.label ?: "—"} (slot ${active?.slot ?: 1})",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        Text(
            "Typing uses Layout 1 until Layout 2 is set. Changing the active slot's layout applies " +
                "immediately. A layout already used by another configured slot is not offered again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchKeyCard(
    snapshot: PrefsSnapshot,
    onChoosePreset: () -> Unit,
) {
    val canSwitch = snapshot.activeLayouts().size >= 2
    SectionCard("Language-switch key") {
        Text(
            "Choose the fixed hardware shortcut that cycles the configured layouts.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SlotRow(
            title = "Switch key",
            value = snapshot.switchPreset.label,
            enabled = canSwitch,
            onClick = onChoosePreset,
        )
        if (!canSwitch) {
            Text(
                "Add Layout 2 above to enable layout switching.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Text(
                presetHelp(snapshot.switchPreset),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.15f),
        )
    }
}

@Composable
private fun SlotRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else contentColor,
            )
            Text(
                value,
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
                fontWeight = FontWeight.Medium,
            )
        }
        if (enabled) {
            Text(
                "Change",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun presetHelp(preset: SwitchPreset): String = when (preset) {
    SwitchPreset.DISABLED ->
        "Layout cycling is off. Caps Lock keeps its normal helper role."

    SwitchPreset.CAPS_LOCK ->
        "Press Caps Lock to cycle. Caps Lock is repurposed and no longer toggles capitals; use Shift."

    SwitchPreset.RIGHT_ALT_TAP ->
        "Tap Right Alt to cycle. Hold it with another key for AltGr characters."

    SwitchPreset.ALT_SHIFT ->
        "Hold left Alt and Shift to cycle once. Keys are blocked until both are released."

    SwitchPreset.CTRL_SPACE ->
        "Press Ctrl+Space to cycle. Android or an app may reserve this shortcut."
}

private fun readRuntime(context: Context, snapshot: PrefsSnapshot): RuntimeStatus {
    val direct = ImeController.hasDirectPermission(context)
    val bluetooth = ImeController.hasBluetoothConnectPermission(context)
    val notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    val notificationManager = context.getSystemService(NotificationManager::class.java)
    val notificationsEnabled = notificationManager?.areNotificationsEnabled() ?: true
    return RuntimeStatus(
        helperEnabled = ImeController.isHelperEnabled(context),
        helperActive = ImeController.isHelperActive(context),
        currentImeLabel = ImeController.currentImeLabel(context),
        directPermission = direct,
        bluetoothPermission = bluetooth,
        notificationsPermission = notifications,
        notificationsEnabled = notificationsEnabled,
    )
}

private fun openImeSettings(context: Context) {
    startSafely(context) { Intent(Settings.ACTION_INPUT_METHOD_SETTINGS) }
}

private fun openKeyboardPicker(context: Context) {
    val imm = context.getSystemService(InputMethodManager::class.java)
    if (imm == null) {
        startSafely(context) { Intent(Settings.ACTION_INPUT_METHOD_SETTINGS) }
        return
    }
    try {
        imm.showInputMethodPicker()
    } catch (_: Exception) {
        startSafely(context) { Intent(Settings.ACTION_INPUT_METHOD_SETTINGS) }
    }
}

private fun openAppDetails(context: Context) {
    startSafely(context) {
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
    }
}

private fun openNotificationSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val launched = startSafely(context) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        if (launched) return
    }
    openAppDetails(context)
}

private fun startSafely(context: Context, intentFactory: () -> Intent): Boolean = try {
    context.startActivity(intentFactory())
    true
} catch (_: Exception) {
    Toast.makeText(context, "Could not open system settings", Toast.LENGTH_SHORT).show()
    false
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    try {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
        }
    } catch (_: Exception) {
        Toast.makeText(context, "Could not copy", Toast.LENGTH_SHORT).show()
    }
}
