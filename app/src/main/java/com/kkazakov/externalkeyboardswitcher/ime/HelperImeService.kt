package com.kkazakov.externalkeyboardswitcher.ime

import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.InputDevice
import android.widget.Toast
import com.kkazakov.externalkeyboardswitcher.data.ActiveLayout
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.data.LayoutCatalog
import com.kkazakov.externalkeyboardswitcher.data.LayoutRepository
import com.kkazakov.externalkeyboardswitcher.data.LayoutTable
import com.kkazakov.externalkeyboardswitcher.notifications.LayoutIndicator

/**
 * Hardware-keyboard helper IME. It intentionally creates no input view: the
 * phone's normal keyboard is another system IME. While this service is active,
 * an attached hardware keyboard's scan codes are remapped and text is committed
 * through the current InputConnection.
 */
class HelperImeService : InputMethodService() {

    private lateinit var prefs: AppPrefs
    private lateinit var engine: KeyEngine
    private var activeSlots: List<ActiveLayout> = emptyList()
    private var tables: List<LayoutTable> = emptyList()

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && key in RELOAD_KEYS) {
            reloadConfig()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = AppPrefs(this)
        val loaded = loadConfig(prefs.snapshot())
        activeSlots = loaded.slots
        tables = loaded.tables
        engine = KeyEngine(EngineConfig(tables, loaded.activeIndex, loaded.preset))
        prefs.registerListener(prefsListener)
    }

    override fun onDestroy() {
        LayoutIndicator.hide(this)
        prefs.unregisterListener(prefsListener)
        super.onDestroy()
    }

    private data class LoadedConfig(
        val slots: List<ActiveLayout>,
        val tables: List<LayoutTable>,
        val activeIndex: Int,
        val preset: com.kkazakov.externalkeyboardswitcher.data.SwitchPreset,
    )

    private fun loadConfig(snapshot: com.kkazakov.externalkeyboardswitcher.data.PrefsSnapshot): LoadedConfig {
        val pairs = snapshot.activeLayouts().mapNotNull { active ->
            val table = LayoutRepository.load(applicationContext, active.layoutId)
            if (table == null) null else active to table
        }
        var slots = pairs.map { it.first }
        var layouts = pairs.map { it.second }
        if (layouts.isEmpty()) {
            LayoutRepository.load(applicationContext, LayoutCatalog.defaultId)?.let { fallback ->
                slots = listOf(ActiveLayout(1, LayoutCatalog.defaultId))
                layouts = listOf(fallback)
            }
        }
        val idx = slots.indexOfFirst { it.slot == snapshot.activeSlot }.coerceAtLeast(0)
        return LoadedConfig(
            slots = slots,
            tables = layouts,
            activeIndex = idx,
            preset = snapshot.switchPreset,
        )
    }

    private fun reloadConfig() {
        if (!::engine.isInitialized) return
        val loaded = loadConfig(prefs.snapshot())
        activeSlots = loaded.slots
        tables = loaded.tables
        engine.updateConfig(EngineConfig(tables, loaded.activeIndex, loaded.preset))
    }

    override fun onStartInput(attribute: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (::engine.isInitialized) engine.resetForFocusChange()
        LayoutIndicator.refresh(this, true)
    }

    override fun onFinishInput() {
        if (::engine.isInitialized) engine.resetForFocusChange()
        super.onFinishInput()
    }

    override fun onWindowHidden() {
        if (::engine.isInitialized) engine.resetForFocusChange()
        super.onWindowHidden()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean = true

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!shouldHandle(event)) return super.onKeyDown(keyCode, event)
        val result = engine.onEvent(event.toHardwareKey(KeyAction.DOWN))
        return finishResult(result, keyCode, event, down = true)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!shouldHandle(event)) return super.onKeyUp(keyCode, event)
        val result = engine.onEvent(event.toHardwareKey(KeyAction.UP))
        return finishResult(result, keyCode, event, down = false)
    }

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        if (!shouldHandle(event)) return super.onKeyMultiple(keyCode, repeatCount, event)
        val result = engine.onEvent(event.toHardwareKey(KeyAction.MULTIPLE, repeatCount))
        val consumed = finishResult(result, keyCode, event, down = true, multiple = repeatCount)
        return consumed
    }

    private fun finishResult(
        result: EngineResult,
        keyCode: Int,
        event: KeyEvent,
        down: Boolean,
        multiple: Int? = null,
    ): Boolean {
        result.commitText?.let { text ->
            if (text.isNotEmpty()) {
                currentInputConnection?.commitText(text, 1)
            }
        }
        result.newActiveIndex?.let(::onActiveLayoutChanged)
        if (result.consumed) return true
        return if (multiple != null) {
            super.onKeyMultiple(keyCode, multiple, event)
        } else if (down) {
            super.onKeyDown(keyCode, event)
        } else {
            super.onKeyUp(keyCode, event)
        }
    }

    private fun onActiveLayoutChanged(index: Int) {
        val active = activeSlots.getOrNull(index) ?: return
        val label = tables.getOrNull(index)?.label
            ?: LayoutCatalog.label(active.layoutId)
        prefs.setActiveSlot(active.slot)
        LayoutIndicator.refresh(this, true)
        Toast.makeText(applicationContext, "Layout: $label", Toast.LENGTH_SHORT).show()
    }

    private fun shouldHandle(event: KeyEvent): Boolean {
        if (event.scanCode <= 0) return false
        if (event.deviceId < 0) return false
        val device = InputDevice.getDevice(event.deviceId) ?: return false
        return !device.isVirtual
    }

    private fun KeyEvent.toHardwareKey(action: KeyAction, multipleCount: Int = 0): HardwareKey =
        HardwareKey(
            scanCode = scanCode,
            action = action,
            repeatCount = if (action == KeyAction.MULTIPLE) multipleCount else repeatCount,
            deviceId = deviceId,
            metaState = metaState,
        )

    companion object {
        private val RELOAD_KEYS = setOf(
            AppPrefs.KEY_SLOT_1,
            AppPrefs.KEY_SLOT_2,
            AppPrefs.KEY_SLOT_3,
            AppPrefs.KEY_THIRD_ENABLED,
            AppPrefs.KEY_SWITCH_PRESET,
        )
    }
}
