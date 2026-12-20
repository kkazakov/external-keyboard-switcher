package com.kkazakov.externalkeyboardswitcher.ime

import com.kkazakov.externalkeyboardswitcher.data.KeyCell
import com.kkazakov.externalkeyboardswitcher.data.LayoutTable
import com.kkazakov.externalkeyboardswitcher.data.SwitchPreset

enum class KeyAction { DOWN, UP, MULTIPLE }

data class HardwareKey(
    val scanCode: Int,
    val action: KeyAction,
    val repeatCount: Int = 0,
    val deviceId: Int = 0,
    val metaState: Int = 0,
)

data class EngineResult(
    val consumed: Boolean,
    val commitText: String? = null,
    val newActiveIndex: Int? = null,
)

data class EngineConfig(
    val tables: List<LayoutTable>,
    val activeIndex: Int,
    val preset: SwitchPreset,
)

/**
 * Pure hardware-key state machine. It owns modifiers, Caps Lock, dead keys and
 * layout cycling; the InputMethodService only adapts Android KeyEvents and
 * commits returned text through the current InputConnection.
 */
class KeyEngine(config: EngineConfig) {

    private var tables: List<LayoutTable> = emptyList()
    private var activeIndex: Int = 0
    private var preset: SwitchPreset = SwitchPreset.DISABLED

    private var shiftL = false
    private var shiftR = false
    private var ctrlL = false
    private var ctrlR = false
    private var altL = false
    private var altR = false
    private var metaL = false
    private var metaR = false
    private var capsLatch = false

    private var pendingDead: Int? = null
    private val consumedKeys = HashSet<Long>()
    private val swallowRepeats = HashSet<Long>()

    private var altShiftTriggered = false
    private var altShiftDirty = false
    private var altShiftLockout = false
    private var rightAltTapCandidate = false

    private enum class Modifier { SHIFT_L, SHIFT_R, CTRL_L, CTRL_R, ALT_L, ALT_R, META_L, META_R, CAPS }

    init {
        updateConfig(config)
    }

    /** Reloads layout data and preset. Transient key state is reset; Caps Lock survives. */
    fun updateConfig(config: EngineConfig) {
        tables = config.tables.toList()
        activeIndex = config.activeIndex.coerceIn(0, (tables.size - 1).coerceAtLeast(0))
        preset = if (tables.size < 2) SwitchPreset.DISABLED else config.preset
        resetTransient()
        if (preset == SwitchPreset.CAPS_LOCK) capsLatch = false
    }

    /** Called on input finish/focus change. Caps Lock and active layout survive. */
    fun resetForFocusChange() {
        resetTransient()
    }

    private fun resetTransient() {
        shiftL = false
        shiftR = false
        ctrlL = false
        ctrlR = false
        altL = false
        altR = false
        metaL = false
        metaR = false
        pendingDead = null
        consumedKeys.clear()
        swallowRepeats.clear()
        altShiftTriggered = false
        altShiftDirty = false
        altShiftLockout = false
        rightAltTapCandidate = false
    }

    fun onEvent(key: HardwareKey): EngineResult = when (key.action) {
        KeyAction.DOWN -> onDown(key)
        KeyAction.UP -> onUp(key)
        KeyAction.MULTIPLE -> onDown(key)
    }

    private fun table(): LayoutTable? = tables.getOrNull(activeIndex)

    private fun idOf(key: HardwareKey): Long =
        (key.deviceId.toLong() shl 32) xor (key.scanCode.toLong() and 0xffffffffL)

    private fun modifierOf(scanCode: Int): Modifier? = when (scanCode) {
        SCAN_SHIFT_L -> Modifier.SHIFT_L
        SCAN_SHIFT_R -> Modifier.SHIFT_R
        SCAN_CTRL_L -> Modifier.CTRL_L
        SCAN_CTRL_R -> Modifier.CTRL_R
        SCAN_ALT_L -> Modifier.ALT_L
        SCAN_ALT_R -> Modifier.ALT_R
        SCAN_META_L -> Modifier.META_L
        SCAN_META_R -> Modifier.META_R
        SCAN_CAPS_LOCK -> Modifier.CAPS
        else -> null
    }

    private fun onDown(key: HardwareKey): EngineResult {
        val isInitialDown = key.action == KeyAction.DOWN && key.repeatCount == 0
        val isMultiple = key.action == KeyAction.MULTIPLE
        val id = idOf(key)
        val modifier = modifierOf(key.scanCode)
        if (modifier != null) {
            return onModifierDown(key, modifier, isInitialDown)
        }

        if (altR) rightAltTapCandidate = false

        if (!isInitialDown && id in swallowRepeats) {
            return EngineResult(consumed = true)
        }

        // Alt+Shift lockout: swallow non-modifier keys until the chord is released.
        if (altShiftLockout) {
            consumedKeys += id
            swallowRepeats += id
            return EngineResult(consumed = true)
        }

        // Ctrl+Space preset. Repeats and modifier-held variants never cycle.
        if (key.scanCode == SCAN_SPACE && preset == SwitchPreset.CTRL_SPACE) {
            if (isInitialDown && exactCtrlSpaceState(key)) {
                val next = cycleActive()
                consumedKeys += id
                swallowRepeats += id
                return EngineResult(consumed = true, newActiveIndex = next)
            }
        }

        // Pending dead key + Backspace cancels; + Space commits the spacing glyph only.
        if (pendingDead != null) {
            if (key.scanCode == SCAN_BACKSPACE) {
                pendingDead = null
                consumedKeys += id
                swallowRepeats += id
                return EngineResult(consumed = true)
            }
            if (key.scanCode == SCAN_SPACE && (isInitialDown || isMultiple)) {
                val old = pendingDead!!
                pendingDead = null
                val spacing = table()?.spacingFor(old) ?: ""
                consumedKeys += id
                swallowRepeats += id
                return EngineResult(consumed = true, commitText = spacing)
            }
        }

        // Ctrl / Meta / left-Alt shortcuts pass through natively; only right Alt is AltGr.
        if (isShortcutHeld(key)) {
            pendingDead = null
            return EngineResult(consumed = false)
        }

        val current = table() ?: return EngineResult(consumed = false)

        if (!current.hasKey(key.scanCode)) {
            var flush: String? = null
            pendingDead?.let {
                flush = current.spacingFor(it)
                pendingDead = null
            }
            return EngineResult(consumed = false, commitText = flush)
        }

        val cell = current.cell(
            scanCode = key.scanCode,
            shift = isShiftHeld(key),
            altGr = isAltGrHeld(key),
            caps = capsLatch,
        )
        if (cell == null) {
            // The key exists in this layout, but this modifier combination has no glyph.
            consumedKeys += id
            swallowRepeats += id
            return EngineResult(consumed = true)
        }

        return when (cell) {
            is KeyCell.Dead -> {
                if (!isInitialDown || id in swallowRepeats) {
                    return EngineResult(consumed = true)
                }
                val oldSpacing = pendingDead?.let { current.spacingFor(it) }
                pendingDead = cell.index
                consumedKeys += id
                swallowRepeats += id
                EngineResult(consumed = true, commitText = oldSpacing)
            }

            is KeyCell.Text -> {
                val out = if (pendingDead != null) {
                    val dead = pendingDead!!
                    pendingDead = null
                    val base = cell.text
                    current.compose(dead, base)
                        ?: (current.spacingFor(dead) + base)
                } else if (isMultiple) {
                    cell.text.repeat(key.repeatCount.coerceIn(1, MAX_MULTIPLE_COUNT))
                } else {
                    cell.text
                }
                consumedKeys += id
                EngineResult(consumed = true, commitText = out)
            }
        }
    }

    private fun onModifierDown(key: HardwareKey, modifier: Modifier, isInitialDown: Boolean): EngineResult {
        if (modifier != Modifier.ALT_R && altR) rightAltTapCandidate = false

        if (modifier == Modifier.CAPS) {
            if (isInitialDown) {
                if (preset == SwitchPreset.CAPS_LOCK && tables.size >= 2) {
                    val next = cycleActive()
                    return EngineResult(consumed = true, newActiveIndex = next)
                }
                if (preset != SwitchPreset.CAPS_LOCK) capsLatch = !capsLatch
            }
            return EngineResult(consumed = true)
        }

        if (modifier == Modifier.ALT_R) {
            if (!isInitialDown) return EngineResult(consumed = true)
            val wasHeld = altR
            altR = true
            rightAltTapCandidate = !wasHeld && preset == SwitchPreset.RIGHT_ALT_TAP &&
                tables.size >= 2 && noOtherTapModifiers(key)
            return EngineResult(consumed = true)
        }

        if (!isInitialDown) return EngineResult(consumed = true)
        when (modifier) {
            Modifier.SHIFT_L -> shiftL = true
            Modifier.SHIFT_R -> shiftR = true
            Modifier.CTRL_L -> ctrlL = true
            Modifier.CTRL_R -> ctrlR = true
            Modifier.ALT_L -> altL = true
            Modifier.META_L -> metaL = true
            Modifier.META_R -> metaR = true
            else -> Unit
        }

        val cycle = evaluateAltShiftChord()
        return if (cycle != null) {
            EngineResult(consumed = true, newActiveIndex = cycle)
        } else {
            EngineResult(consumed = true)
        }
    }

    private fun onUp(key: HardwareKey): EngineResult {
        val modifier = modifierOf(key.scanCode)
        if (modifier != null) {
            when (modifier) {
                Modifier.ALT_R -> {
                    val wasHeld = altR
                    altR = false
                    val tap = wasHeld && preset == SwitchPreset.RIGHT_ALT_TAP &&
                        rightAltTapCandidate && tables.size >= 2
                    rightAltTapCandidate = false
                    if (tap) {
                        val next = cycleActive()
                        return EngineResult(consumed = true, newActiveIndex = next)
                    }
                }

                Modifier.CAPS -> Unit

                Modifier.SHIFT_L -> shiftL = false
                Modifier.SHIFT_R -> shiftR = false
                Modifier.CTRL_L -> ctrlL = false
                Modifier.CTRL_R -> ctrlR = false
                Modifier.ALT_L -> altL = false
                Modifier.META_L -> metaL = false
                Modifier.META_R -> metaR = false
            }
            if (modifier != Modifier.ALT_R) evaluateAltShiftChord()
            return EngineResult(consumed = true)
        }

        val id = idOf(key)
        if (consumedKeys.remove(id)) {
            swallowRepeats.remove(id)
            return EngineResult(consumed = true)
        }
        return EngineResult(consumed = false)
    }

    private fun evaluateAltShiftChord(): Int? {
        val chordHeld = altL && (shiftL || shiftR)
        if (!chordHeld) {
            altShiftTriggered = false
            altShiftDirty = false
            if (!altL && !shiftL && !shiftR) altShiftLockout = false
            return null
        }
        if (altShiftLockout || preset != SwitchPreset.ALT_SHIFT || tables.size < 2) return null
        if (altShiftTriggered || altShiftDirty) return null
        if (altR || ctrlL || ctrlR || metaL || metaR) {
            altShiftDirty = true
            return null
        }
        altShiftTriggered = true
        altShiftLockout = true
        return cycleActive()
    }

    private fun cycleActive(): Int? {
        if (tables.size < 2) return null
        activeIndex = (activeIndex + 1) % tables.size
        pendingDead = null
        return activeIndex
    }

    private fun isShiftHeld(key: HardwareKey): Boolean =
        shiftL || shiftR || (key.metaState and META_SHIFT_ON) != 0

    private fun isAltGrHeld(key: HardwareKey): Boolean =
        altR || (key.metaState and META_ALT_RIGHT_ON) != 0

    private fun isShortcutHeld(key: HardwareKey): Boolean {
        val ctrl = ctrlL || ctrlR || (key.metaState and META_CTRL_ON) != 0
        val meta = metaL || metaR || (key.metaState and META_META_ON) != 0
        val leftAlt = altL || (
            !altR &&
                (key.metaState and META_ALT_ON) != 0 &&
                (key.metaState and META_ALT_RIGHT_ON) == 0
            )
        return ctrl || meta || leftAlt
    }

    private fun exactCtrlSpaceState(key: HardwareKey): Boolean {
        val ctrl = ctrlL || ctrlR || (key.metaState and META_CTRL_ON) != 0
        val shift = isShiftHeld(key)
        val otherAlt = altL || altR || (key.metaState and META_ALT_ON) != 0
        val meta = metaL || metaR || (key.metaState and META_META_ON) != 0
        return ctrl && !shift && !otherAlt && !meta
    }

    private fun noOtherTapModifiers(key: HardwareKey): Boolean {
        if (shiftL || shiftR || ctrlL || ctrlR || altL || metaL || metaR) return false
        val blocking = META_SHIFT_ON or META_CTRL_ON or META_META_ON or META_ALT_LEFT_ON
        return (key.metaState and blocking) == 0
    }

    companion object {
        private const val MAX_MULTIPLE_COUNT = 1000

        // Linux evdev key codes delivered as KeyEvent.getScanCode().
        const val SCAN_BACKSPACE = 14
        const val SCAN_SPACE = 57
        const val SCAN_CAPS_LOCK = 58
        const val SCAN_SHIFT_L = 42
        const val SCAN_SHIFT_R = 54
        const val SCAN_CTRL_L = 29
        const val SCAN_CTRL_R = 97
        const val SCAN_ALT_L = 56
        const val SCAN_ALT_R = 100
        const val SCAN_META_L = 125
        const val SCAN_META_R = 126

        // KeyEvent meta-state bits as defined by android.view.KeyEvent.
        private const val META_SHIFT_ON = 0x1
        private const val META_ALT_ON = 0x2
        private const val META_ALT_LEFT_ON = 0x10
        private const val META_ALT_RIGHT_ON = 0x20
        private const val META_CTRL_ON = 0x1000
        private const val META_META_ON = 0x10000
    }
}
