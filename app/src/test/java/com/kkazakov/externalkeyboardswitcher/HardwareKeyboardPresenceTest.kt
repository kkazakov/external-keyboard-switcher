package com.kkazakov.externalkeyboardswitcher

import android.view.InputDevice
import com.kkazakov.externalkeyboardswitcher.ime.HardwareKeyboardPresence
import com.kkazakov.externalkeyboardswitcher.ime.HardwareKeyboardPresence.DeviceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareKeyboardPresenceTest {

    private fun info(
        virtual: Boolean = false,
        enabled: Boolean = true,
        external: Boolean = true,
        sources: Int = InputDevice.SOURCE_KEYBOARD,
        keyboardType: Int = InputDevice.KEYBOARD_TYPE_ALPHABETIC,
    ) = DeviceInfo(
        isVirtual = virtual,
        isEnabled = enabled,
        isExternal = external,
        sources = sources,
        keyboardType = keyboardType,
    )

    @Test
    fun `attached alphabetic keyboard counts as hardware keyboard`() {
        assertTrue(HardwareKeyboardPresence.isHardwareKeyboard(info()))
        assertTrue(
            HardwareKeyboardPresence.anyHardwareKeyboard(
                listOf(info(virtual = true), info()),
            ),
        )
    }

    @Test
    fun `no devices means no hardware keyboard`() {
        assertFalse(HardwareKeyboardPresence.anyHardwareKeyboard(emptyList()))
    }

    @Test
    fun `virtual devices never count`() {
        assertFalse(HardwareKeyboardPresence.isHardwareKeyboard(info(virtual = true)))
    }

    @Test
    fun `disabled devices never count`() {
        assertFalse(HardwareKeyboardPresence.isHardwareKeyboard(info(enabled = false)))
    }

    @Test
    fun `built in non external alphabetic keyboard never counts`() {
        // Xiaomi tablets expose a permanent "Xiaomi Keyboard" device that is
        // non-virtual, enabled, SOURCE_KEYBOARD and KEYBOARD_TYPE_ALPHABETIC,
        // but IsExternal=false. It must not look like an attached keyboard.
        assertFalse(HardwareKeyboardPresence.isHardwareKeyboard(info(external = false)))
        assertFalse(
            HardwareKeyboardPresence.anyHardwareKeyboard(
                listOf(info(external = false)),
            ),
        )
    }

    @Test
    fun `non keyboard sources never count`() {
        assertFalse(
            HardwareKeyboardPresence.isHardwareKeyboard(
                info(sources = InputDevice.SOURCE_TOUCHSCREEN),
            ),
        )
        assertFalse(
            HardwareKeyboardPresence.isHardwareKeyboard(
                info(sources = InputDevice.SOURCE_MOUSE),
            ),
        )
        assertFalse(
            HardwareKeyboardPresence.isHardwareKeyboard(
                info(sources = InputDevice.SOURCE_DPAD),
            ),
        )
    }

    @Test
    fun `keyboard source combined with other sources still counts`() {
        assertTrue(
            HardwareKeyboardPresence.isHardwareKeyboard(
                info(sources = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_MOUSE),
            ),
        )
    }

    @Test
    fun `non alphabetic keyboard types never count`() {
        assertFalse(
            HardwareKeyboardPresence.isHardwareKeyboard(
                info(keyboardType = InputDevice.KEYBOARD_TYPE_NONE),
            ),
        )
        assertFalse(
            HardwareKeyboardPresence.isHardwareKeyboard(
                info(keyboardType = InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC),
            ),
        )
    }
}
