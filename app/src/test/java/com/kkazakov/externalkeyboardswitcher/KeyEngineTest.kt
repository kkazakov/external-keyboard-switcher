package com.kkazakov.externalkeyboardswitcher

import com.kkazakov.externalkeyboardswitcher.data.DeadKeyInfo
import com.kkazakov.externalkeyboardswitcher.data.KeyCell
import com.kkazakov.externalkeyboardswitcher.data.LayoutTable
import com.kkazakov.externalkeyboardswitcher.data.SwitchPreset
import com.kkazakov.externalkeyboardswitcher.ime.EngineConfig
import com.kkazakov.externalkeyboardswitcher.ime.HardwareKey
import com.kkazakov.externalkeyboardswitcher.ime.KeyAction
import com.kkazakov.externalkeyboardswitcher.ime.KeyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyEngineTest {

    // Linux evdev scan codes.
    private val backspace = 14
    private val q = 16
    private val enter = 28
    private val ctrlL = 29
    private val a = 30
    private val s = 31
    private val d = 32
    private val qwerty = 16
    private val shiftL = 42
    private val shiftR = 54
    private val space = 57
    private val capsLock = 58
    private val altL = 56
    private val altR = 100
    private val metaL = 125

    private val device = 7

    private fun down(scan: Int, repeat: Int = 0, meta: Int = 0, dev: Int = device) =
        HardwareKey(scan, KeyAction.DOWN, repeat, dev, meta)

    private fun up(scan: Int, meta: Int = 0, dev: Int = device) =
        HardwareKey(scan, KeyAction.UP, 0, dev, meta)

    private fun multiple(scan: Int, count: Int, meta: Int = 0, dev: Int = device) =
        HardwareKey(scan, KeyAction.MULTIPLE, count, dev, meta)

    private fun text(value: String?): KeyCell? = value?.let { KeyCell.Text(it) }

    private fun row(
        normal: String?,
        shift: String? = normal,
        altGr: String? = normal,
        altGrShift: String? = altGr,
        capsNormal: String? = normal,
        capsShift: String? = shift,
        capsAltGr: String? = altGr,
        capsAltGrShift: String? = altGrShift,
    ): Array<KeyCell?> = arrayOf(
        text(normal),
        text(shift),
        text(altGr),
        text(altGrShift),
        text(capsNormal),
        text(capsShift),
        text(capsAltGr),
        text(capsAltGrShift),
    )

    private fun table(
        id: String,
        rows: Map<Int, Array<KeyCell?>>,
        deadKeys: List<DeadKeyInfo> = emptyList(),
        compose: Map<String, String> = emptyMap(),
    ) = LayoutTable(id, id, rows, deadKeys, compose)

    private fun english() = table(
        "en_us",
        mapOf(
            qwerty to row("q", "Q", "q", "Q", "Q", "q", "Q", "q"),
            a to row("a", "A", "á", "Á", "A", "a", "Á", "á"),
            s to row("s", "S"),
            d to row("d", "D"),
        ),
    )

    private fun german() = table(
        "de_de",
        mapOf(
            a to row("ä", "Ä"),
            s to row("s", "S"),
            d to row("d", "D"),
        ),
    )

    private fun russian() = table(
        "ru_ru",
        mapOf(a to row("ф", "Ф", capsNormal = "Ф", capsShift = "ф")),
    )

    private fun deadCells(index: Int): Array<KeyCell?> = Array(8) { KeyCell.Dead(index) }

    private fun deadTable() = table(
        "dead",
        mapOf(
            a to deadCells(0),
            s to row("e", "E", capsNormal = "E", capsShift = "e"),
            d to row("q", "Q", capsNormal = "Q", capsShift = "q"),
        ),
        deadKeys = listOf(DeadKeyInfo(mark = "\u0302", spacing = "^")),
        compose = mapOf(LayoutTable.composeKey(0, "e") to "ê", LayoutTable.composeKey(0, "E") to "Ê"),
    )

    @Test
    fun `plain shifted and altgr characters are committed and up is consumed`() {
        val engine = KeyEngine(EngineConfig(listOf(english()), 0, SwitchPreset.DISABLED))

        val plain = engine.onEvent(down(a))
        assertTrue(plain.consumed)
        assertEquals("a", plain.commitText)
        assertTrue(engine.onEvent(up(a)).consumed)

        engine.onEvent(down(shiftL))
        val shifted = engine.onEvent(down(a))
        assertEquals("A", shifted.commitText)
        engine.onEvent(up(a))
        engine.onEvent(up(shiftL))

        engine.onEvent(down(altR))
        val altGr = engine.onEvent(down(a))
        assertEquals("á", altGr.commitText)
        engine.onEvent(up(a))
        engine.onEvent(up(altR))

        val second = engine.onEvent(down(d))
        assertEquals("d", second.commitText)
        // A second device/scan pair keeps independent consumed state.
        assertTrue(engine.onEvent(up(d, dev = 99)).consumed.not())
    }

    @Test
    fun `unmapped keys pass through and repeat commits once per down`() {
        val engine = KeyEngine(EngineConfig(listOf(english()), 0, SwitchPreset.DISABLED))
        engine.onEvent(down(a))
        engine.onEvent(up(a))

        val repeated = engine.onEvent(down(a, repeat = 2))
        assertTrue(repeated.consumed)
        assertEquals("a", repeated.commitText)

        val enterResult = engine.onEvent(down(enter))
        assertFalse(enterResult.consumed)
        assertNull(enterResult.commitText)
        assertFalse(engine.onEvent(up(enter)).consumed)

        val spaceResult = engine.onEvent(down(space))
        assertFalse(spaceResult.consumed)
        assertFalse(engine.onEvent(up(space)).consumed)
    }

    @Test
    fun `caps lock toggles latch and uses precomputed caps cells`() {
        val engine = KeyEngine(EngineConfig(listOf(english()), 0, SwitchPreset.DISABLED))
        assertTrue(engine.onEvent(down(capsLock)).consumed)
        assertTrue(engine.onEvent(up(capsLock)).consumed)

        assertEquals("A", engine.onEvent(down(a)).commitText)
        engine.onEvent(up(a))

        engine.onEvent(down(shiftL))
        assertEquals("a", engine.onEvent(down(a)).commitText)
        engine.onEvent(up(a))
        engine.onEvent(up(shiftL))

        engine.onEvent(down(altR))
        assertEquals("Á", engine.onEvent(down(a)).commitText)
        engine.onEvent(up(a))
        engine.onEvent(up(altR))

        engine.onEvent(down(capsLock))
        engine.onEvent(up(capsLock))
        assertEquals("a", engine.onEvent(down(a)).commitText)
        engine.onEvent(up(a))
    }

    @Test
    fun `caps lock preset cycles without toggling the caps latch`() {
        val engine = KeyEngine(
            EngineConfig(listOf(english(), german()), 0, SwitchPreset.CAPS_LOCK),
        )
        val result = engine.onEvent(down(capsLock))
        assertTrue(result.consumed)
        assertEquals(1, result.newActiveIndex)
        assertTrue(engine.onEvent(down(capsLock, repeat = 1)).newActiveIndex == null)
        assertTrue(engine.onEvent(up(capsLock)).consumed)

        // The active table is now German, and Caps Lock did not uppercase the letter.
        val letter = engine.onEvent(down(a))
        assertEquals("ä", letter.commitText)
        assertNull(engine.onEvent(down(a, repeat = 1)).newActiveIndex)
    }

    @Test
    fun `right alt tap cycles on release while altgr plus key does not`() {
        val engine = KeyEngine(
            EngineConfig(listOf(english(), german()), 0, SwitchPreset.RIGHT_ALT_TAP),
        )
        // AltGr + key maps an accented character and is not a tap.
        engine.onEvent(down(altR))
        val altGr = engine.onEvent(down(a))
        assertEquals("á", altGr.commitText)
        engine.onEvent(up(a))
        assertNull(engine.onEvent(up(altR)).newActiveIndex)

        // Pure Right Alt tap cycles on key-up.
        assertNull(engine.onEvent(down(altR)).newActiveIndex)
        val tap = engine.onEvent(up(altR))
        assertEquals(1, tap.newActiveIndex)

        // A tap with Shift held is not a pure tap.
        assertNull(engine.onEvent(down(shiftL)).newActiveIndex)
        assertNull(engine.onEvent(down(altR)).newActiveIndex)
        assertNull(engine.onEvent(up(altR)).newActiveIndex)
        assertTrue(engine.onEvent(up(shiftL)).consumed)
    }

    @Test
    fun `alt shift cycles once and blocks keys until both chord keys are released`() {
        val engine = KeyEngine(
            EngineConfig(listOf(english(), german(), russian()), 0, SwitchPreset.ALT_SHIFT),
        )
        assertTrue(engine.onEvent(down(altL)).consumed)
        val chord = engine.onEvent(down(shiftL))
        assertTrue(chord.consumed)
        assertEquals(1, chord.newActiveIndex)

        // Keys are swallowed while the chord is still held, even after one modifier is released.
        assertTrue(engine.onEvent(down(s)).consumed)
        assertNull(engine.onEvent(down(s)).commitText)
        assertTrue(engine.onEvent(up(s)).consumed)
        assertTrue(engine.onEvent(up(shiftL)).consumed)
        assertTrue(engine.onEvent(down(qwerty)).consumed)
        assertNull(engine.onEvent(down(qwerty)).commitText)
        assertTrue(engine.onEvent(up(qwerty)).consumed)
        assertTrue(engine.onEvent(up(altL)).consumed)

        // Typing works again after the full release; table index is now 1 (German).
        val letter = engine.onEvent(down(a))
        assertEquals("ä", letter.commitText)
        engine.onEvent(up(a))

        // Right Alt + Shift is not the left-Alt chord.
        engine.onEvent(down(altR))
        engine.onEvent(down(shiftR))
        engine.onEvent(up(shiftR))
        assertNull(engine.onEvent(up(altR)).newActiveIndex)
    }

    @Test
    fun `ctrl space cycles once and consumes space repeats and up`() {
        val engine = KeyEngine(
            EngineConfig(listOf(english(), german(), russian()), 0, SwitchPreset.CTRL_SPACE),
        )
        engine.onEvent(down(ctrlL))
        val trigger = engine.onEvent(down(space))
        assertTrue(trigger.consumed)
        assertEquals(1, trigger.newActiveIndex)
        val repeat = engine.onEvent(down(space, repeat = 1))
        assertTrue(repeat.consumed)
        assertNull(repeat.newActiveIndex)
        assertTrue(engine.onEvent(up(space)).consumed)
        assertTrue(engine.onEvent(up(ctrlL)).consumed)

        // Extra Shift prevents the Ctrl+Space trigger and the shortcut passes through.
        engine.onEvent(down(shiftL))
        engine.onEvent(down(ctrlL))
        val pass = engine.onEvent(down(space))
        assertFalse(pass.consumed)
        assertNull(pass.newActiveIndex)
        engine.onEvent(up(space))
        engine.onEvent(up(ctrlL))
        engine.onEvent(up(shiftL))
    }

    @Test
    fun `ctrl and left alt shortcuts pass through and cancel a pending dead key`() {
        val engine = KeyEngine(EngineConfig(listOf(deadTable()), 0, SwitchPreset.DISABLED))
        // ^ then Ctrl+C: pending dead is cancelled, shortcut passes through.
        engine.onEvent(down(a))
        engine.onEvent(up(a))
        engine.onEvent(down(ctrlL))
        val shortcut = engine.onEvent(down(s, meta = 0x1000))
        assertFalse(shortcut.consumed)
        assertNull(shortcut.commitText)
        engine.onEvent(up(s))
        engine.onEvent(up(ctrlL))

        // No pending dead is left behind.
        val next = engine.onEvent(down(s, meta = 0))
        assertEquals("e", next.commitText)
        engine.onEvent(up(s))

        // Left Alt passes through.
        engine.onEvent(down(altL))
        val altPass = engine.onEvent(down(s))
        assertFalse(altPass.consumed)
        engine.onEvent(up(s))
        engine.onEvent(up(altL))
    }

    @Test
    fun `dead keys compose with printable keys`() {
        val engine = KeyEngine(EngineConfig(listOf(deadTable()), 0, SwitchPreset.DISABLED))
        val dead = engine.onEvent(down(a))
        assertTrue(dead.consumed)
        assertNull(dead.commitText)
        assertTrue(engine.onEvent(up(a)).consumed)

        // Repeats of the dead key are swallowed.
        assertTrue(engine.onEvent(down(a, repeat = 2)).consumed)
        assertNull(engine.onEvent(down(a, repeat = 2)).commitText)

        val composed = engine.onEvent(down(s))
        assertTrue(composed.consumed)
        assertEquals("ê", composed.commitText)
        engine.onEvent(up(s))

        // Non-composing base falls back to spacing + base.
        engine.onEvent(down(a))
        engine.onEvent(up(a))
        val fallback = engine.onEvent(down(d))
        assertEquals("^q", fallback.commitText)
        engine.onEvent(up(d))
    }

    @Test
    fun `dead key plus space commits spacing only and consumes space`() {
        val engine = KeyEngine(EngineConfig(listOf(deadTable()), 0, SwitchPreset.DISABLED))
        engine.onEvent(down(a))
        engine.onEvent(up(a))
        val spaceResult = engine.onEvent(down(space))
        assertTrue(spaceResult.consumed)
        assertEquals("^", spaceResult.commitText)
        assertTrue(engine.onEvent(down(space, repeat = 1)).consumed)
        assertNull(engine.onEvent(down(space, repeat = 1)).commitText)
        assertTrue(engine.onEvent(up(space)).consumed)

        // Next normal space passes through.
        assertFalse(engine.onEvent(down(space)).consumed)
        engine.onEvent(up(space))
    }

    @Test
    fun `dead key plus backspace cancels and later backspace passes through`() {
        val engine = KeyEngine(EngineConfig(listOf(deadTable()), 0, SwitchPreset.DISABLED))
        engine.onEvent(down(a))
        engine.onEvent(up(a))
        val cancel = engine.onEvent(down(backspace))
        assertTrue(cancel.consumed)
        assertNull(cancel.commitText)
        assertTrue(engine.onEvent(down(backspace, repeat = 1)).consumed)
        assertTrue(engine.onEvent(up(backspace)).consumed)

        val normal = engine.onEvent(down(backspace))
        assertFalse(normal.consumed)
        assertFalse(engine.onEvent(up(backspace)).consumed)
    }

    @Test
    fun `dead key plus native functional key flushes spacing and passes the key`() {
        val engine = KeyEngine(EngineConfig(listOf(deadTable()), 0, SwitchPreset.DISABLED))
        engine.onEvent(down(a))
        engine.onEvent(up(a))
        val enterResult = engine.onEvent(down(enter))
        assertFalse(enterResult.consumed)
        assertEquals("^", enterResult.commitText)
        assertFalse(engine.onEvent(up(enter)).consumed)

        // Pending was cleared, so a following printable has no spacing prefix.
        assertEquals("e", engine.onEvent(down(s)).commitText)
    }

    @Test
    fun `two dead keys commit the first spacing and keep the second pending`() {
        val engine = KeyEngine(EngineConfig(listOf(deadTable()), 0, SwitchPreset.DISABLED))
        engine.onEvent(down(a))
        engine.onEvent(up(a))
        val second = engine.onEvent(down(a))
        assertTrue(second.consumed)
        assertEquals("^", second.commitText)
        engine.onEvent(up(a))
        val composed = engine.onEvent(down(s))
        assertEquals("ê", composed.commitText)
    }

    @Test
    fun `focus reset clears dead and modifier state but keeps caps lock`() {
        val engine = KeyEngine(EngineConfig(listOf(deadTable()), 0, SwitchPreset.DISABLED))
        engine.onEvent(down(capsLock))
        engine.onEvent(up(capsLock))
        engine.onEvent(down(shiftL))
        engine.onEvent(down(a))
        engine.onEvent(up(a))
        engine.resetForFocusChange()

        // Pending dead was cleared; Shift state was cleared; Caps still selects the caps cell.
        val next = engine.onEvent(down(s))
        assertEquals("E", next.commitText)
        engine.onEvent(up(s))
        assertFalse(engine.onEvent(up(shiftL)).consumed.not())
    }

    @Test
    fun `multiple action repeats text but never loops switch keys`() {
        val engine = KeyEngine(EngineConfig(listOf(english(), german()), 0, SwitchPreset.DISABLED))
        val repeated = engine.onEvent(multiple(a, 3))
        assertTrue(repeated.consumed)
        assertEquals("aaa", repeated.commitText)
        assertTrue(engine.onEvent(up(a)).consumed)

        val capped = engine.onEvent(multiple(a, 5000))
        assertEquals(1000, capped.commitText?.length)
    }

    @Test
    fun `update config reloads tables and resets caps when caps preset is chosen`() {
        val engine = KeyEngine(EngineConfig(listOf(english()), 0, SwitchPreset.DISABLED))
        engine.onEvent(down(capsLock))
        engine.onEvent(up(capsLock))
        assertEquals("A", engine.onEvent(down(a)).commitText)
        engine.onEvent(up(a))

        engine.updateConfig(EngineConfig(listOf(german(), russian()), 1, SwitchPreset.DISABLED))
        // Caps latch survives a normal table reload.
        assertEquals("Ф", engine.onEvent(down(a)).commitText)
        engine.onEvent(up(a))

        engine.updateConfig(EngineConfig(listOf(german(), russian()), 0, SwitchPreset.CAPS_LOCK))
        assertEquals("ä", engine.onEvent(down(a)).commitText)
        engine.onEvent(up(a))

        engine.updateConfig(EngineConfig(listOf(english()), 0, SwitchPreset.ALT_SHIFT))
        // A single-layout configuration silently disables switching presets.
        engine.onEvent(down(altL))
        engine.onEvent(down(shiftL))
        engine.onEvent(up(shiftL))
        engine.onEvent(up(altL))
        assertEquals("a", engine.onEvent(down(a)).commitText)
    }

}
