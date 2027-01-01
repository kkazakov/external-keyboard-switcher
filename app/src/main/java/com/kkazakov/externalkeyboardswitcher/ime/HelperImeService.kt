package com.kkazakov.externalkeyboardswitcher.ime

import android.content.SharedPreferences
import android.hardware.input.InputManager
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.InputDevice
import android.widget.Toast
import com.kkazakov.externalkeyboardswitcher.data.ActiveLayout
import com.kkazakov.externalkeyboardswitcher.data.AppPrefs
import com.kkazakov.externalkeyboardswitcher.data.LayoutCatalog
import com.kkazakov.externalkeyboardswitcher.data.LayoutRepository
import com.kkazakov.externalkeyboardswitcher.data.LayoutTable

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

    private val inputManager: InputManager
        get() = getSystemService(InputManager::class.java)

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = handleDeviceChanged()

        override fun onInputDeviceChanged(deviceId: Int) = handleDeviceChanged()

        override fun onInputDeviceRemoved(deviceId: Int) = handleDeviceChanged()
    }

    private var deviceListenerRegistered = false

    override fun onCreate() {
        super.onCreate()
        prefs = AppPrefs(this)
        val loaded = loadConfig(prefs.snapshot())
        activeSlots = loaded.slots
        tables = loaded.tables
        engine = KeyEngine(EngineConfig(tables, loaded.activeIndex, loaded.preset))
        prefs.registerListener(prefsListener)
        // Watch for keyboard attach/detach for the service lifetime, not just
        // while an editor is bound, so disabling Bluetooth from the launcher
        // still triggers the fallback.
        registerDeviceListener()
    }

    override fun onDestroy() {
        unregisterDeviceListener()
        prefs.unregisterListener(prefsListener)
        super.onDestroy()
    }

    private fun registerDeviceListener() {
        if (deviceListenerRegistered) return
        runCatching {
            inputManager.registerInputDeviceListener(deviceListener, Handler(Looper.getMainLooper()))
        }.onSuccess { deviceListenerRegistered = true }
    }

    private fun unregisterDeviceListener() {
        if (!deviceListenerRegistered) return
        runCatching { inputManager.unregisterInputDeviceListener(deviceListener) }
        deviceListenerRegistered = false
    }

    /**
     * The helper has no input view, so while it is selected there is no
     * on-screen keyboard at all. If no hardware keyboard is attached there
     * is nothing to remap; hand input back to the last internal IME so the
     * soft keyboard shows instead of leaving the user with no keyboard.
     * When a keyboard is attached, the helper simply stays active. A
     * system-level "hard keyboard" toggle does not change this: it is a
     * hint, not a guarantee that a device is present.
     */
    private fun ensureKeyboardFallback() {
        if (!hasHardwareKeyboard()) switchToLastInternalIme()
    }

    private fun handleDeviceChanged() {
        // No binding guard: disabling Bluetooth (or unplugging a keyboard)
        // from the launcher or Quick Settings fires this while no editor is
        // bound, and the fallback must still run. The device listener is
        // registered onCreate and kept for the service lifetime, so a
        // removal is observed even when nothing is being edited.
        ensureKeyboardFallback()
    }

    private fun hasHardwareKeyboard(): Boolean {
        val deviceIds = runCatching { InputDevice.getDeviceIds() }.getOrNull() ?: return false
        for (id in deviceIds) {
            val device = runCatching { InputDevice.getDevice(id) }.getOrNull() ?: continue
            if (HardwareKeyboardPresence.isHardwareKeyboard(HardwareKeyboardPresence.infoOf(device))) {
                return true
            }
        }
        return false
    }

    /**
     * Restore the last internal IME. switchToLastInputMethod is the
     * permission-free path; the ADB-granted WRITE_SECURE_SETTINGS write is
     * the fallback, and the stored preference survives a helper that was
     * never switched away from.
     */
    private fun switchToLastInternalIme() {
        val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        val token = window?.window?.decorView?.windowToken
        if (imm != null && token != null) {
            runCatching { imm.switchToLastInputMethod(token) }
                .getOrNull()?.let { if (it) return }
        }
        val saved = prefs.snapshot().lastInternalImeId?.takeIf { it.isNotBlank() } ?: return
        val target = com.kkazakov.externalkeyboardswitcher.switching.ImeController
            .canonicalize(saved) ?: return
        runCatching {
            android.provider.Settings.Secure.putInt(
                contentResolver,
                android.provider.Settings.Secure.SELECTED_INPUT_METHOD_SUBTYPE,
                -1,
            )
            android.provider.Settings.Secure.putString(
                contentResolver,
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD,
                target.flattenToShortString(),
            )
        }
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
        registerDeviceListener()
        ensureKeyboardFallback()
    }

    override fun onFinishInput() {
        // Keep the device listener registered: a keyboard can disappear
        // while no editor is bound, and the next onStartInput is too late
        // to have observed the removal.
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
