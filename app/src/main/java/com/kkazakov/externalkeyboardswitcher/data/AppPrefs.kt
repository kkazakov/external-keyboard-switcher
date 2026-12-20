package com.kkazakov.externalkeyboardswitcher.data

import android.content.Context
import android.content.SharedPreferences

data class ActiveLayout(
    val slot: Int,
    val layoutId: String,
) {
    val label: String get() = LayoutCatalog.label(layoutId)
}

data class PrefsSnapshot(
    val slot1: String,
    val slot2: String?,
    val slot3: String?,
    val thirdEnabled: Boolean,
    val activeSlot: Int,
    val switchPreset: SwitchPreset,
    val autoSwitchBluetooth: Boolean,
    val showLayoutIndicator: Boolean,
    val lastInternalImeId: String?,
    val activeBluetoothKeyboardAddress: String?,
) {
    /** Configured slots in cycle order. Slot 1 is always present when valid data exists. */
    fun activeLayouts(): List<ActiveLayout> = buildList {
        add(ActiveLayout(1, slot1))
        slot2?.let { add(ActiveLayout(2, it)) }
        if (thirdEnabled) {
            slot3?.let { add(ActiveLayout(3, it)) }
        }
    }

    fun activeIndex(): Int {
        val layouts = activeLayouts()
        val index = layouts.indexOfFirst { it.slot == activeSlot }
        return if (index >= 0) index else 0
    }

    fun activeSlotForIndex(index: Int): Int? = activeLayouts().getOrNull(index)?.slot

    fun layoutUsedByOtherSlot(slot: Int, layoutId: String): Boolean =
        activeLayouts().any { it.slot != slot && it.layoutId == layoutId }

    fun isFullAutoReady(helperEnabled: Boolean, directPermission: Boolean): Boolean =
        helperEnabled && directPermission && activeLayouts().size >= 2
}

class AppPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun snapshot(): PrefsSnapshot {
        val slot1Raw = prefs.getString(KEY_SLOT_1, LayoutCatalog.defaultId)
        val slot2Raw = prefs.getString(KEY_SLOT_2, "")?.takeIf { it.isNotEmpty() }
        val thirdRaw = prefs.getBoolean(KEY_THIRD_ENABLED, false)
        val slot3Raw = prefs.getString(KEY_SLOT_3, "")?.takeIf { it.isNotEmpty() }
        val presetRaw = SwitchPreset.fromStorage(prefs.getString(KEY_SWITCH_PRESET, null))
        val activeRaw = prefs.getInt(KEY_ACTIVE_SLOT, 1)
        return sanitize(
            PrefsSnapshot(
                slot1 = slot1Raw ?: LayoutCatalog.defaultId,
                slot2 = slot2Raw,
                slot3 = slot3Raw,
                thirdEnabled = thirdRaw,
                activeSlot = activeRaw,
                switchPreset = presetRaw,
                autoSwitchBluetooth = prefs.getBoolean(KEY_AUTO_SWITCH_BLUETOOTH, true),
                showLayoutIndicator = prefs.getBoolean(KEY_SHOW_LAYOUT_INDICATOR, false),
                lastInternalImeId = prefs.getString(KEY_LAST_INTERNAL_IME, "")?.takeIf { it.isNotEmpty() },
                activeBluetoothKeyboardAddress = prefs.getString(KEY_ACTIVE_BT_KEYBOARD, "")?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    private fun sanitize(input: PrefsSnapshot): PrefsSnapshot {
        val slot1 = input.slot1.takeIf { LayoutCatalog.isKnown(it) } ?: LayoutCatalog.defaultId
        val slot2 = input.slot2
            ?.takeIf { LayoutCatalog.isKnown(it) && it != slot1 }
        val thirdEnabled = input.thirdEnabled && slot2 != null
        val slot3 = input.slot3
            ?.takeIf { thirdEnabled && LayoutCatalog.isKnown(it) && it != slot1 && it != slot2 }
        var next = input.copy(
            slot1 = slot1,
            slot2 = slot2,
            slot3 = slot3,
            thirdEnabled = thirdEnabled,
            switchPreset = input.switchPreset,
            lastInternalImeId = input.lastInternalImeId?.takeIf { it.isNotBlank() },
            activeBluetoothKeyboardAddress = input.activeBluetoothKeyboardAddress?.takeIf { it.isNotBlank() },
        )
        val activeSlots = next.activeLayouts().map { it.slot }
        if (next.activeSlot !in activeSlots) next = next.copy(activeSlot = 1)
        if (next.activeLayouts().size < 2) next = next.copy(switchPreset = SwitchPreset.DISABLED)
        return next
    }

    @Synchronized
    private fun write(next: PrefsSnapshot, synchronous: Boolean = false) {
        val editor = prefs.edit()
            .putString(KEY_SLOT_1, next.slot1)
            .putString(KEY_SLOT_2, next.slot2 ?: "")
            .putBoolean(KEY_THIRD_ENABLED, next.thirdEnabled)
            .putString(KEY_SLOT_3, next.slot3 ?: "")
            .putInt(KEY_ACTIVE_SLOT, next.activeSlot)
            .putString(KEY_SWITCH_PRESET, next.switchPreset.storageValue)
            .putBoolean(KEY_AUTO_SWITCH_BLUETOOTH, next.autoSwitchBluetooth)
            .putBoolean(KEY_SHOW_LAYOUT_INDICATOR, next.showLayoutIndicator)
            .putString(KEY_LAST_INTERNAL_IME, next.lastInternalImeId ?: "")
            .putString(KEY_ACTIVE_BT_KEYBOARD, next.activeBluetoothKeyboardAddress ?: "")
        if (synchronous) editor.commit() else editor.apply()
    }

    @Synchronized
    private fun mutate(block: (PrefsSnapshot) -> PrefsSnapshot): PrefsSnapshot {
        val next = sanitize(block(snapshot()))
        write(next)
        return next
    }

    fun setSlot(slot: Int, layoutId: String?): PrefsSnapshot = mutate { current ->
        when (slot) {
            1 -> {
                if (layoutId != null && LayoutCatalog.isKnown(layoutId)) current.copy(slot1 = layoutId)
                else current
            }

            2 -> {
                if (layoutId == null) {
                    current.copy(
                        slot2 = null,
                        thirdEnabled = false,
                        slot3 = null,
                        activeSlot = 1,
                        switchPreset = SwitchPreset.DISABLED,
                    )
                } else {
                    current.copy(slot2 = layoutId)
                }
            }

            3 -> if (layoutId != null && LayoutCatalog.isKnown(layoutId)) {
                current.copy(slot3 = layoutId)
            } else {
                current.copy(slot3 = null)
            }

            else -> current
        }
    }

    fun setThirdEnabled(enabled: Boolean): PrefsSnapshot = mutate { current ->
        if (enabled && current.slot2 == null) return@mutate current
        if (!enabled) {
            current.copy(
                thirdEnabled = false,
                slot3 = null,
                activeSlot = if (current.activeSlot == 3) 1 else current.activeSlot,
            )
        } else {
            current.copy(thirdEnabled = true)
        }
    }

    fun setSwitchPreset(preset: SwitchPreset): PrefsSnapshot = mutate { current ->
        if (preset == SwitchPreset.DISABLED || current.activeLayouts().size >= 2) {
            current.copy(switchPreset = preset)
        } else {
            current.copy(switchPreset = SwitchPreset.DISABLED)
        }
    }

    fun setAutoSwitchBluetooth(enabled: Boolean): PrefsSnapshot =
        mutate { it.copy(autoSwitchBluetooth = enabled) }

    fun setShowLayoutIndicator(enabled: Boolean): PrefsSnapshot =
        mutate { it.copy(showLayoutIndicator = enabled) }

    fun setLastInternalImeId(imeId: String?): PrefsSnapshot =
        mutate { it.copy(lastInternalImeId = imeId) }

    fun setActiveBluetoothKeyboardAddress(address: String?): PrefsSnapshot =
        mutate { it.copy(activeBluetoothKeyboardAddress = address) }

    @Synchronized
    fun setActiveSlot(slot: Int): PrefsSnapshot {
        val current = snapshot()
        if (current.activeLayouts().none { it.slot == slot }) return current
        val next = current.copy(activeSlot = slot)
        write(next, synchronous = true)
        return next
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val FILE_NAME = "keyboard_helper"

        const val KEY_SLOT_1 = "layout_slot_1"
        const val KEY_SLOT_2 = "layout_slot_2"
        const val KEY_SLOT_3 = "layout_slot_3"
        const val KEY_THIRD_ENABLED = "third_layout_enabled"
        const val KEY_ACTIVE_SLOT = "active_layout_slot"
        const val KEY_SWITCH_PRESET = "switch_preset"
        const val KEY_AUTO_SWITCH_BLUETOOTH = "auto_switch_bluetooth"
        const val KEY_SHOW_LAYOUT_INDICATOR = "show_layout_indicator"
        const val KEY_LAST_INTERNAL_IME = "last_internal_ime_id"
        const val KEY_ACTIVE_BT_KEYBOARD = "active_bt_keyboard_address"

        val LAYOUT_KEYS = setOf(
            KEY_SLOT_1,
            KEY_SLOT_2,
            KEY_SLOT_3,
            KEY_THIRD_ENABLED,
            KEY_ACTIVE_SLOT,
            KEY_SWITCH_PRESET,
        )
    }
}
