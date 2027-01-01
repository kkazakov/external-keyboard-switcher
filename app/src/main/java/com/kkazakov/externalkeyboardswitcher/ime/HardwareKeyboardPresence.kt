package com.kkazakov.externalkeyboardswitcher.ime

import android.view.InputDevice

/**
 * Whether a physical (non-virtual) keyboard device is currently attached.
 *
 * The helper IME has no input view, so while it is selected the system shows
 * no on-screen keyboard at all. When no hardware keyboard is attached the
 * helper therefore has nothing to remap, and input should fall back to the
 * last internal (soft) IME instead of leaving the user with no keyboard.
 */
object HardwareKeyboardPresence {

    /** Snapshot of the device traits the predicate needs. */
    data class DeviceInfo(
        val isVirtual: Boolean,
        val isEnabled: Boolean,
        val isExternal: Boolean,
        val sources: Int,
        val keyboardType: Int,
    )

    /** Map a live [InputDevice] to its [DeviceInfo] snapshot. */
    fun infoOf(device: InputDevice): DeviceInfo = DeviceInfo(
        isVirtual = device.isVirtual,
        isEnabled = device.isEnabled,
        isExternal = device.isExternal,
        sources = device.sources,
        keyboardType = device.keyboardType,
    )

    /**
     * True only for a real, enabled, alphabetic, external keyboard. This
     * mirrors the event filter in [HelperImeService.shouldHandle]: virtual
     * devices (on-screen keyboards, emulators) and non-keyboard sources
     * (touchscreen, mouse, gamepad, dpad) never count, and a device with no
     * alphabetic keyboard type carries no characters to remap.
     *
     * External is load-bearing: Xiaomi tablets (and other OEM boards) expose
     * a permanent built-in "Xiaomi Keyboard" device — non-virtual, enabled,
     * SOURCE_KEYBOARD, KEYBOARD_TYPE_ALPHABETIC — that never appears or
     * disappears, so without the external test it looks like a keyboard is
     * always attached even with no Bluetooth keyboard connected.
     *
     * The source test must require every bit of [InputDevice.SOURCE_KEYBOARD]:
     * a bare `and != 0` also matches the shared button class bit, which
     * SOURCE_DPAD and other button devices carry without being keyboards.
     */
    fun isHardwareKeyboard(info: DeviceInfo): Boolean =
        !info.isVirtual &&
            info.isEnabled &&
            info.isExternal &&
            info.sources and InputDevice.SOURCE_KEYBOARD ==
            InputDevice.SOURCE_KEYBOARD &&
            info.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC

    /** True when at least one attached device is a hardware keyboard. */
    fun anyHardwareKeyboard(devices: Iterable<DeviceInfo>): Boolean =
        devices.any(::isHardwareKeyboard)
}
