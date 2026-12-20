package com.kkazakov.externalkeyboardswitcher.switching

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.ime.HelperImeService
import com.kkazakov.externalkeyboardswitcher.notifications.LayoutIndicator

enum class SwitchTarget { TOGGLE, HELPER, INTERNAL }

sealed interface SwitchOutcome {
    data class Switched(val target: ComponentName, val label: String?) : SwitchOutcome
    data class AlreadyActive(val target: ComponentName, val label: String?) : SwitchOutcome
    data class DirectUnavailable(val target: ComponentName, val label: String?) : SwitchOutcome
    data class DirectFailed(val target: ComponentName, val label: String?, val cause: Throwable? = null) :
        SwitchOutcome

    data object HelperNotEnabled : SwitchOutcome
    data object NoInternalIme : SwitchOutcome
}

object ImeController {

    private enum class Desired { HELPER, INTERNAL }

    fun canonicalize(component: ComponentName): ComponentName {
        val className = if (component.className.startsWith(".")) {
            component.packageName + component.className
        } else {
            component.className
        }
        return ComponentName(component.packageName, className)
    }

    fun canonicalize(id: String?): ComponentName? {
        if (id.isNullOrBlank()) return null
        return ComponentName.unflattenFromString(id)?.let(::canonicalize)
    }

    fun same(a: ComponentName, b: ComponentName): Boolean =
        a.packageName == b.packageName && a.className == b.className

    fun helperComponent(context: Context): ComponentName =
        canonicalize(ComponentName(context, HelperImeService::class.java))

    fun enabledImeInfos(context: Context): List<InputMethodInfo> {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        return imm?.getEnabledInputMethodList().orEmpty()
    }

    fun isHelperEnabled(context: Context): Boolean {
        val helper = helperComponent(context)
        return enabledImeInfos(context).any { info ->
            canonicalize(info.id)?.let { same(it, helper) } == true
        }
    }

    fun currentIme(context: Context): ComponentName? {
        val raw = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        return canonicalize(raw)
    }

    fun isHelperActive(context: Context): Boolean {
        val current = currentIme(context) ?: return false
        return same(current, helperComponent(context))
    }

    fun hasDirectPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasBluetoothConnectPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    fun labelFor(context: Context, component: ComponentName): String? {
        val target = canonicalize(component)
        return enabledImeInfos(context).firstOrNull { info ->
            canonicalize(info.id)?.let { same(it, target) } == true
        }?.let { info ->
            runCatching { info.loadLabel(context.packageManager).toString() }.getOrNull()
        }
    }

    fun currentImeLabel(context: Context): String? {
        val current = currentIme(context) ?: return null
        return labelFor(context, current)
            ?: current.className.substringAfterLast('.')
    }

    private fun findInternalIme(
        context: Context,
        prefs: AppPrefs,
        enabled: List<InputMethodInfo>,
        helper: ComponentName,
    ): ComponentName? {
        val nonHelper = enabled.mapNotNull { canonicalize(it.id) }
            .filter { !same(it, helper) }
        if (nonHelper.isEmpty()) return null
        val saved = canonicalize(prefs.snapshot().lastInternalImeId)
        if (saved != null) {
            nonHelper.firstOrNull { same(it, saved) }?.let { return it }
        }
        return nonHelper.first()
    }

    /**
     * Performs a keyboard switch. It only touches IME preferences when it is
     * about to switch toward the helper (so a picker fallback can still restore
     * the current phone keyboard). Secure settings are written only when the
     * ADB-granted permission is present; otherwise the caller receives
     * DirectUnavailable and must fall back to the system picker/notification.
     */
    fun performSwitch(context: Context, prefs: AppPrefs, target: SwitchTarget): SwitchOutcome {
        try {
            return performSwitchInternal(context, prefs, target)
        } finally {
            LayoutIndicator.refresh(context, isHelperActive(context))
        }
    }

    private fun performSwitchInternal(
        context: Context,
        prefs: AppPrefs,
        target: SwitchTarget,
    ): SwitchOutcome {
        val helper = helperComponent(context)
        val enabled = enabledImeInfos(context)
        val current = currentIme(context)
        val desired = when (target) {
            SwitchTarget.HELPER -> Desired.HELPER
            SwitchTarget.INTERNAL -> Desired.INTERNAL
            SwitchTarget.TOGGLE -> if (current != null && same(current, helper)) Desired.INTERNAL else Desired.HELPER
        }

        val targetComponent: ComponentName
        val targetLabel: String?
        if (desired == Desired.HELPER) {
            if (current != null && same(current, helper)) {
                return SwitchOutcome.AlreadyActive(helper, labelFor(context, helper))
            }
            val helperEnabled = enabled.any { info ->
                canonicalize(info.id)?.let { same(it, helper) } == true
            }
            if (!helperEnabled) return SwitchOutcome.HelperNotEnabled
            targetComponent = helper
            targetLabel = labelFor(context, helper)
            if (current != null) {
                prefs.setLastInternalImeId(current.flattenToString())
            }
        } else {
            if (current != null && !same(current, helper)) {
                return SwitchOutcome.AlreadyActive(current, labelFor(context, current))
            }
            val internal = findInternalIme(context, prefs, enabled, helper)
                ?: return SwitchOutcome.NoInternalIme
            targetComponent = internal
            targetLabel = labelFor(context, internal)
        }

        if (!hasDirectPermission(context)) {
            return SwitchOutcome.DirectUnavailable(targetComponent, targetLabel)
        }

        return try {
            val resolver = context.contentResolver
            Settings.Secure.putInt(resolver, Settings.Secure.SELECTED_INPUT_METHOD_SUBTYPE, -1)
            val written = Settings.Secure.putString(
                resolver,
                Settings.Secure.DEFAULT_INPUT_METHOD,
                targetComponent.flattenToShortString(),
            )
            val now = currentIme(context)
            if (written && now != null && same(now, targetComponent)) {
                SwitchOutcome.Switched(targetComponent, targetLabel)
            } else {
                SwitchOutcome.DirectFailed(targetComponent, targetLabel)
            }
        } catch (error: Exception) {
            SwitchOutcome.DirectFailed(targetComponent, targetLabel, error)
        }
    }

    fun openInputMethodSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}
