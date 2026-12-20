# Implementation Plan — External Keyboard Switcher (Android 10+)

This document specifies a clean, Android-only replacement for the analysed External Keyboard Helper Pro 7.6 APK. It covers how the original works, what was decided during the requirements grilling, and how to build the smaller app without writing application code here.

> **Status:** historical design rationale. The shipped app is named External Keyboard Switcher with application ID `com.kkazakov.externalkeyboardswitcher`. In addition to the planned launcher entries and Bluetooth switching, it exposes a Quick Settings tile (`KeyboardSwitchTileService`) that mirrors the Switch keyboard icon. See [README.md](../README.md) for the current user, build, and release documentation.

## 0. Locked decisions

| Area | Decision |
|---|---|
| Platform | Android 10+ (minimum API 29), phones and tablets, one app module |
| Stack | Native Kotlin + Jetpack Compose; no Flutter |
| Hardware scope | Bluetooth keyboards only. Pairing and HID connection stay in Android Settings. No USB features, no scanning, no pairing UI, no in-app connection management |
| Launcher entries | Exactly two: **Switch** (toggles the active keyboard; no app screen) and **Settings** |
| Keyboard switching | Hybrid. One-tap switch plus toast when `WRITE_SECURE_SETTINGS` was granted through a one-time ADB setup; otherwise open Android's system keyboard picker. The app never pretends a silent switch happened |
| Automatic switching (new requirement) | Setting **Switch automatically with Bluetooth keyboard**, **ON by default**: on Bluetooth keyboard connect, activate the helper; on disconnect, restore the phone keyboard |
| Accepted constraints | The user accepts that Bluetooth and USB cannot be separated at the input-device layer, that BLE-only keyboard detection is best-effort, and that silent switching needs a one-time ADB grant. **The app must contain a detailed, offline setup guide explaining exactly how to proceed**, including basic and full-automatic modes |
| Layout catalog | 8 built-in layouts: English (US), English (UK), German QWERTZ, French AZERTY, Russian, Ukrainian, Bulgarian (BDS/Typewriter), Bulgarian (Phonetic) |
| Layout slots | Slot 1 and slot 2 selectable, slot 3 optional; active layouts are cycled in slot order; duplicates are prevented |
| Language-switch key | Fixed presets only, no key capture: Disabled (default), Caps Lock, Right Alt tap, Alt + Shift, Ctrl + Space |
| Layout data | Generated from Apache-2.0 AOSP layout files, not copied from the paid APK |
| Persistence | One SharedPreferences file; no database, network, analytics, or accounts |

The app never sees plaintext beyond the current editor's key events. It performs no logging of typed characters.

## 1. How the original APK works

### 1.1 Evidence and inventory

All findings in this section are **seen** by static inspection of `com.apedroid.hwkeyboardhelper_7.6_67.apk` with `aapt`, `apktool 3.0.3`, and `jadx 1.5.7`. No runtime or device test was performed; forward-looking behaviour in later sections is a plan and must be verified on hardware.

- Package `com.apedroid.hwkeyboardhelper`, version 7.6 (67), SHA-256 `f3c74d6aa126573142b9b343cc25b5f64c7a2f4ec287abf639d559b12adb43cc`.
- Minimum SDK 16, target SDK 33, one `classes.dex`, no native libraries, 591 resource entries, 91 raw layout tables.
- Java implementation on the old Android Support/AppCompat libraries. Thirty-five app classes in `com.apedroid.hwkeyboardhelper`; the bulk of behaviour is in `IME`, `Preferences`, `Keymap`, and the receivers.
- Declared permissions include legacy Bluetooth, `BLUETOOTH_CONNECT`, `POST_NOTIFICATIONS`, `WRITE_SETTINGS`, storage, and Wi-Fi toggling. **`WRITE_SECURE_SETTINGS` is not declared.**

### 1.2 Components

| Component | Launcher label / role | Observed behaviour |
|---|---|---|
| `DefaultActivity` | “EKH Settings” launcher entry | Invisible activity. Checks whether the helper IME is enabled. If not, shows a toast and opens `android.settings.INPUT_METHOD_SETTINGS`. Otherwise requests `BLUETOOTH_CONNECT` (API 31+) and `POST_NOTIFICATIONS` (API 33+), then opens `Preferences`. |
| `ChooserActivity` | “EKH Switch IME” launcher entry | Shows a small screen with “Switch IME” and “Close”. If the helper IME is disabled, redirects to system keyboard settings. On the first run (no `keyboardLayout` preference), opens `Preferences` instead. Otherwise requests permissions and, when ready, opens the system keyboard picker automatically after one second. The button also calls `InputMethodManager.showInputMethodPicker()`. It never changes the default IME itself. |
| `IME` | Input method service | The actual remapper. Declared with `BIND_INPUT_METHOD` and `res/xml/ime_method.xml`. It has no input view override and no soft keyboard UI. `onEvaluateFullscreenMode` returns false; `onEvaluateInputViewShown` returns true. |
| `Preferences` | Legacy `PreferenceActivity` | Large settings tree: autodetect layout, layout slots, combining-character options, key sounds, repeat handling, keyboard detection, mapping customization, switching settings, voice key, debugging, and more. |
| `SwitchkeyActivity` | Legacy `PreferenceActivity` screen | Captures a hardware key's scan code through a custom EditText (`ScancodeEditText`); offers Shift and Alt checkboxes, a “disabled” checkbox, and “no on-screen message”. Stores `switchKey`, `switchKeyShift`, `switchKeyAlt`, `noSwitchMsg`. |
| `BTReceiver` | Manifest receiver | Listens to Bluetooth HID, HID connection-state, and ACL connected/disconnected actions. Delays by `(detectionDelay + 2)` seconds, counts keyboard input devices, compares against learned counts, and shows toasts/notifications. Notifications open `ChooserActivity`. |
| `USBReceiver` | Manifest receiver | Same mechanism for USB/DOCK broadcasts; disabled by preference by default. |
| Other activities | Custom key/string/shortcut editors, voice key, debugging, test area, about, reset autolearning, brightness | Outside the simplified product. |

### 1.3 IME remapping pipeline

The essential behaviour is **seen** in `IME.onKeyDown`, `IME.onKeyUp`, `handleKeycodeRemapping`, `handleCharacterRemapping`, `switchKeyHandling`, `Keymap`, and `Key`.

1. Hardware key events reach the custom IME only while it is the selected default IME and an editor is connected. The service first filters events, tracks Shift/Ctrl/Alt/AltGr/Meta and Caps Lock, and then handles every event on both key down and key up.
2. **Language-switch key:** checked before remapping. A bound switch combination is a physical scan code plus optional Shift and optional Alt requirements (`switchKeyShift`, `switchKeyAlt`). Alt includes either Alt key, so AltGr satisfies it. On key down, the active slot advances 1 → 2 → (3 only when `enableThird` is set) → 1, is persisted as `currentLayoutNum`, and a toast announces the slot and layout name unless `noSwitchMsg` is set. Both down and up are consumed. Key repeats are not explicitly filtered in this handler.
3. **Voice key:** another optional scan-code-plus-modifiers binding; excluded from the lean app.
4. **Layout lookup:** layouts are resource IDs mapped from numeric locale/CC codes in `Preferences.CC2RES`. `loadKeymap` loads slot 1, 2, or 3 and creates a `Keymap`.
5. **Keycode remapping:** `handleKeycodeRemapping` handles modifier keys and Android key codes: Backspace, Enter, Tab, Escape, arrows/Home/End/Page keys, F-keys, app-launch categories, brightness, Wi-Fi/Bluetooth toggles, media keys, plus special legacy hacks. It sends synthesized key events through `InputConnection.sendKeyEvent` or performs an action. Some keys are consumed as pure modifier state; others are forwarded.
6. **Character remapping:** `handleCharacterRemapping` resolves a character from the mapped key using Shift/Ctrl/Alt/AltGr/Caps state, then `InputConnection.commitText` commits it. It also contains dead-key handling, Hangul Jamo composition, emoji/string/shortcut ranges, and Ctrl/F-key emulation. Unmapped character keys can fall through to `KeyEvent.getUnicodeChar()`, which relies on the system's current physical layout (**inferred** from the code path).

### 1.4 Layout tables and switch configuration

- Raw table format (**seen**): each line is `scanCode capsMode token...`. `capsMode` 0–5 selects caps-lock behaviour; the remaining tokens are up to six glyphs in order normal, Shift, AltGr, AltGr+Shift, Alt, Alt+Shift. A caps mode of 2 instead stores an Android key code, which `Key` marks as an `isKeycode()` entry. Glyphs are one character or `0xNNNN` escapes.
- Files are sparse overrides. For example, `us.txt` has only five useful rows (Escape→Back, volume, brightness, comma); `us_fallback.txt`, `us_failsafe.txt`, and `us_numlock.txt` can be layered in. Unlisted keys depend on system remapping. `fr.txt`, `ru.txt`, and `ua.txt` override more keys.
- The APK bundles 91 raw files covering far more languages and variants than this project needs, plus 4,000+ lines of decompiled app logic for the extras.
- **Switch-key capture:** `ScancodeEditText.onKeyPreIme` records `KeyEvent.getScanCode()` (plus a mouse-button hack); Shift/Alt are separate checkboxes, not part of the captured combination. Ctrl, Meta, modifier-only chords (Alt+Shift), and arbitrary multi-key combinations are not representable.
- **Dead keys:** character outputs in Unicode combining ranges 0x0300–0x036F are treated as pending combining characters; a large `DEAD` lookup composes the next character. Other ranges 0x2400–0x241F map to custom strings and 0x2410–0x241F to shortcuts. Korean Jamo composition is implemented separately.

### 1.5 Bluetooth detection in the original

- `BTReceiver` registers for `HID_DEVICE_STATE_CHANGED`, `android.bluetooth.input.profile.action.CONNECTION_STATE_CHANGED`, and ACL connected/disconnected/requested broadcasts.
- It does not identify a keyboard from the Bluetooth device. After a delay it counts input devices whose `InputDevice.getKeyboardType()` is alphabetic (`2`), using `LazyNumDevices.getNum`; the legacy mode counts all input devices. It then performs an auto-learning comparison with saved `numkeyboards` and `lastnumkeyboards`.
- When the count rises and the helper is not the default IME, it shows “Bluetooth keyboard connected!” plus a notification whose action opens `ChooserActivity`. When the count falls and the helper is the default IME, it shows “Bluetooth keyboard removed!” plus the same kind of notification. **It never switches the IME automatically**; the user must open the chooser and pick.
- Because it counts keyboard-capable input devices rather than verifying Bluetooth transport, it can include USB or other keyboards. The detection-delay preference, old-style detection, and learning state exist to work around timing and device-count noise.

### 1.6 Keep, replace, drop

| Original behaviour | New plan |
|---|---|
| Scan-code based IME remapping | Keep the concept; rewrite as a clean, tested engine |
| 91 sparse raw layout files with fallback layers | 8 complete, self-contained layouts generated from AOSP source |
| Six glyph columns plus Android key codes, app launches, brightness/Wi-Fi toggles, media hacks | Printable keys plus dead keys only; functional/navigation/shortcut keys pass through natively |
| Caps-lock mode numbers and separate legacy handling | Precomputed outputs for Caps off/on × Shift × AltGr, so layout quirks are data, not runtime branching |
| Three layout slots with optional third | Keep, with two required-before-switching and optional third |
| Switch-key capture with Shift/Alt checkboxes | Replace with four fixed presets plus Disabled; no capture UI |
| Chooser screen with buttons and delayed picker | Transparent Switch entry that performs a direct toggle when permitted, otherwise invokes the picker; toast only |
| Bluetooth and USB receivers, keyboard counting, learning, detection delays | Remove USB and counting hacks. Add one lean Bluetooth ACL receiver for the new automatic-switch setting; Bluetooth class filter and permissions |
| Notifications for connect/disconnect | Only used as the fallback prompt when direct switching is unavailable |
| Locale auto-detection, custom layouts/strings/shortcuts, voice key, Hangul, mouse hacks, sounds, repeat tuning, debug screens | Out of scope |

**Layout licensing:** the paid APK's raw tables and code must not be redistributed. The replacement derives its eight layouts from AOSP's Apache-2.0 `packages/InputDevices` keyboard-layout files (listed in section 5) and preserves the licence notice (**seen** in those AOSP files).

## 2. Platform constraints that shape the design

### 2.1 Silent IME switching is privileged

On Android 10+, a normal application cannot change the default keyboard silently:

- `InputMethodManager.setInputMethod` and `switchToNextInputMethod` require a token belonging to the currently active input method; an Activity has no such token.
- The documented fallback for `WRITE_SECURE_SETTINGS` systems is to update `Settings.Secure.DEFAULT_INPUT_METHOD` and `SELECTED_INPUT_METHOD_SUBTYPE` directly.
- Normal apps can only call `InputMethodManager.showInputMethodPicker()` and let the user choose.
- The IME service itself could switch away from itself, but it cannot switch back to itself while another IME is active.

**Consequence:** the hybrid decision is mandatory. A one-time ADB grant of `WRITE_SECURE_SETTINGS` enables silent one-tap toggles, automatic switching, and toast-only feedback. Without it, the icon opens the system picker and automatic switching becomes an actionable notification. Some OEM builds may still reject or ignore direct secure-setting writes; every direct attempt must verify and fall back to the picker/notification.

### 2.2 Flutter is unsuitable for the core

Flutter cannot provide an Android `InputMethodService`. Flutter's Android text-input plugin is a client of the system IME, not an IME provider. Raw scan codes, modifier ownership, dead-key composition, and `InputConnection` commits must live in Kotlin. The launcher entries, transparent toggle, notification receiver, and IME service are also native Android components. Keeping only the single settings screen in Flutter would add a second runtime, engine size, and a platform-channel boundary for no cross-platform benefit because the app is Android-only. Native Kotlin with Compose is therefore the leaner and more capable choice; Compose adds UI libraries but no second engine or language boundary.

### 2.3 Bluetooth detection is best-effort with public APIs

- Pairing, scanning, and HID connection remain in Android Settings. The app only observes ACL connected/disconnected broadcasts (`BluetoothDevice.ACTION_ACL_CONNECTED` / `ACTION_ACL_DISCONNECTED`), which are exempt from implicit-broadcast restrictions and can wake the app in the background.
- On Android 12+, reading the device's Bluetooth class/address requires the runtime `BLUETOOTH_CONNECT` permission. No `BLUETOOTH_SCAN` or location permission is needed because the app does not scan.
- Keyboard filtering uses the Bluetooth Class of Device: major class peripheral and keyboard device classes (`PERIPHERAL_KEYBOARD` and `PERIPHERAL_KEYBOARD_POINTING`). Headsets, mice, and gamepads are ignored.
- **Limitation:** ACL broadcasts are defined for Classic Bluetooth links. Many Bluetooth LE HID (HOGP) keyboards may not produce a keyboard-class ACL broadcast. Some manufacturers also report non-standard class values. Public Android APIs do not expose a reliable background HID-host connection callback or the transport type of an `InputDevice`. Automatic switching is therefore reliable only for keyboards/phones that emit the expected ACL broadcasts; a BLE-only keyboard may not trigger it. This must be tested with the actual target keyboard. Supporting such keyboards would require a persistent foreground service with transport heuristics or privileged/hidden interfaces, which contradicts the lean design.
- Public APIs also cannot distinguish a Bluetooth `InputDevice` from a USB one. The app therefore has no USB feature, USB receiver, or USB permissions; if a USB keyboard is present while the helper IME is active, the IME engine may still process its key events. Strict USB exclusion is not promised.
- **Accepted for this product:** the Bluetooth/USB limitation and best-effort BLE detection are accepted. They must still be stated in the in-app setup guide, and real-device testing must record whether the target keyboard actually triggers automatic switching.

### 2.4 Other boundaries

- System-reserved keys (power, volume, navigation, Recents, some OS shortcuts) may be consumed by Android before the IME sees them. Switch presets that a device or app reserves (commonly Ctrl+Space) may not work; the settings screen must say so.
- The helper IME has no input view, so no on-screen keyboard appears while it is active. “Internal keyboard” means another installed IME (the phone keyboard). With the helper active and no hardware keyboard, the user must use the Switch icon/notification to return.
- System launcher splash/starting-window animation cannot be fully suppressed on newer Android versions. The Switch entry has no app UI and finishes immediately, but a brief system transition may be visible. Only the Toast is app-controlled.
- Key handling applies only while an editor is connected to the helper IME. Home-screen shortcuts, system UI, and apps that bypass IME input are outside its reach.

## 3. Product specification

### 3.1 Launcher entries

Two launcher activities with distinct adaptive icons, round icons, and monochrome layers:

1. **Switch** (working label; final name TBD): transparent, no UI, excluded from Recents, finishes immediately. It only performs the switch flow and shows a Toast where allowed.
2. **Settings**: opens the single settings screen. On first run it is also the onboarding screen.

Both are exported `MAIN`/`LAUNCHER` entries. No third launcher icon, no home-screen widget, no Quick Settings tile, no onboarding activity.

### 3.2 Switch flow

Inputs: whether the helper IME is enabled, the current default IME, the enabled IME list, remembered internal IME, and direct-switch permission. Shared logic returns one of: switched to helper, switched to internal, helper not enabled, no internal keyboard, direct unavailable, failed.

1. **Helper IME not enabled:** show a Toast (“Enable the helper keyboard first”) and open Android's input-method settings screen; finish. This is the only setup detour from the icon.
2. **Direct permission granted (`WRITE_SECURE_SETTINGS`):**
   - Canonicalise component IDs (relative versus fully qualified class names) before comparing.
   - If the current default is not the helper: remember the current IME as the internal keyboard, then switch the default to the helper. Show Toast “Hardware keyboard helper active”.
   - If the current default is the helper: choose the remembered internal IME if it is still installed and enabled; otherwise the first enabled non-helper IME; otherwise fail. Switch and show Toast “Phone keyboard active”.
   - Write the system subtype selection to none (-1) and the default IME to the target. Read back to confirm. Any missing/disabled target, rejected write, or security failure falls back to the picker flow; never crash or claim success.
   - No internal IME available: show a Toast explaining that another keyboard must be enabled and open input-method settings.
3. **Direct permission absent or switch failed:** call the system input-method picker from the transparent activity, optionally showing a short Toast (“Choose a keyboard”), then finish. The user picks the helper or phone keyboard. The app cannot know the result of the picker and must not show a success toast.
4. **Launch after a notification:** the activity accepts an explicit requested target (helper or internal) so a stale connect prompt cannot toggle in the wrong direction. If the target is already active, show a short “Already active” Toast and dismiss; otherwise perform the requested switch, falling back to the picker. Launcher launches use the default current-state toggle.
5. **Direct switching state:** the switch action is global for the device, not per app. Automatic switching uses the same controller, but it does not show Toasts from the background.

Notifications are cancelled when a switch action is started or the opposite Bluetooth event arrives.

### 3.3 Settings screen

A single scrollable Material 3 screen, immediate-save controls, no navigation drawer, no multi-page hierarchy. Light/dark theme, dynamic colour where available, large touch targets, and content descriptions. Four sections:

#### A. Setup, status, and detailed in-app guide

- Setup summary card:
  - Helper keyboard state: **Not enabled**, **Enabled**, or **Active**.
  - Active keyboard: helper or current phone keyboard name.
  - Bluetooth detection permission: granted, or missing on Android 12+.
  - Notifications: allowed, not needed, or missing on Android 13+.
  - Full automatic switching: **On (one-tap grant active)** or **Off (basic mode)**.
  - Layouts: how many are configured and whether layout switching is available.
- Action buttons: **Enable helper keyboard** (opens Android input-method settings), **Allow Bluetooth detection**, **Allow notifications**, and **Open keyboard picker** as applicable. **Recheck status** manually refreshes after setup and the screen also rechecks automatically on resume.
- Short note that the helper has no on-screen keyboard and the Switch icon returns to the phone keyboard.

##### In-app setup guide

The setup guide is built into the app as offline, plain-language content. It is available at all times from the status card. It starts expanded when any required setup step is missing and collapses to a concise “Full automatic switching active” summary once complete. It uses expandable steps, a visible progress/status line, copy buttons, and accessible headings; no web page, network fetch, video, or external documentation is required.

The guide contains this content:

1. **What you get with and without full setup.** A compact comparison: basic mode always works and uses the system picker for the Switch icon plus notifications for Bluetooth connect/disconnect; full mode performs one-tap and automatic silent switching. Table columns can be **Basic** and **Full automatic**.
2. **Step 1 — Enable the helper keyboard.** What to look for in Android's On-screen keyboard / Manage keyboards screen, the in-app button that opens that screen, and how to return. The helper cannot work until enabled.
3. **Step 2 — Pick layouts and a switch key.** Brief pointer to the sections below; a second layout makes cycling available. This is optional before testing typing but required for the intended product.
4. **Step 3 — Allow Bluetooth detection (Android 12+).** Why the Nearby devices permission is requested (read the keyboard's Bluetooth class/address from connection broadcasts), what the app does **not** do with it (no scanning, pairing, location, or network), and what to do after a denial (open app details/notification settings via the provided button).
5. **Step 4 — Allow notifications (Android 13+), only needed in basic mode.** Explain that these are the fallback switch prompts and setup notices; full mode works without them once the one-tap grant is active.
6. **Step 5 — Optional: turn on full automatic one-tap switching.** A detailed, copyable ADB walkthrough:
   - **What it does:** grants this app `WRITE_SECURE_SETTINGS` once. It lets the app change only the default keyboard and keyboard subtype; it does not require root, install a helper service, or use the network. The grant normally survives reboots; if an app update or OEM policy clears it, the guide says to rerun the command. It can be revoked at any time by ADB or by uninstalling the app.
   - **Prepare the phone:** enable Developer options (typical path: Settings → About phone → tap Build number seven times), then enable USB debugging in Developer options. Note that some manufacturers place this under a different menu or additionally require their “USB debugging (Security settings)” switch.
   - **Connect to a computer:** use a data-capable USB cable, install Android SDK Platform-Tools on Windows, macOS, or Linux, accept the RSA debugging authorization prompt on the phone, and confirm the computer lists the device. The guide explains that no computer is required for basic mode; full mode needs ADB once.
   - **Run the grant once:** show the exact command for the installed package with a **Copy command** button, never an in-app “Grant” button: `adb shell pm grant <application-id> android.permission.WRITE_SECURE_SETTINGS`. The app substitutes its real application ID at display time. Explain that no root or special ROM is required on stock Android.
  - **Wireless alternative (Android 11+):** explain how to open Wireless debugging, pair with the pairing code using the computer's ADB client, connect, and run the same grant command; show the exact forms with copy buttons: `adb pair <phone-ip>:<pairing-port> <pairing-code>` and `adb connect <phone-ip>:<debug-port>`, then the grant command above.
   - **Return and verify:** return to the app; permission is rechecked automatically on resume and **Recheck status** is available. Expected result: “One-tap switching active” and the Switch icon now uses silent toggle plus Toast.
   - **Undo:** `adb shell pm revoke <application-id> android.permission.WRITE_SECURE_SETTINGS` returns the app to basic mode immediately; the app detects this on the next action/resume. Uninstalling also removes it.
   - **If it does not work:** concise troubleshooting for device not listed/unauthorized (accept RSA prompt, replace charge-only cable, switch USB mode), command not found (Platform-Tools not on PATH), package not found (wrong device/user profile or app not installed), grant refused on an OEM build (look for a vendor “USB debugging (Security settings)” or install-unknown-apps restriction; if still refused, use basic mode), wireless debugging dropped (reconnect and rerun), and status still showing basic mode (tap Recheck, verify the exact package ID, revoke then grant again). No step suggests root, Shizuku, or downloading random helper apps.
7. **What works with limited permissions.** After each step the guide states the live result: without Bluetooth permission automatic switching cannot detect keyboards; without notifications, basic-mode prompts cannot appear; without the ADB grant, the Switch icon opens the system picker. The Switch icon always remains usable once the helper IME is enabled.
8. **Known device limits, stated plainly.** Bluetooth and USB keyboards cannot be distinguished by the key engine, so USB keyboards are supported incidentally rather than as a feature. Some Bluetooth LE-only keyboards do not emit the broadcasts automatic switching relies on; those keyboards work with the Switch icon and in the helper, but may not trigger automatic connect/disconnect switching. System-reserved switch chords such as Ctrl+Space may also be unavailable.

#### B. Bluetooth automatic switching

- Toggle **Switch automatically with Bluetooth keyboard**, **default ON**.
- Explanatory text: switching to the helper when a Bluetooth keyboard connects, and back to the phone keyboard when it disconnects. Pairing and connection stay in Android Bluetooth settings.
- Permission/status rows shown as needed:
  - Android 12+: Bluetooth permission missing → button to request `BLUETOOTH_CONNECT`; if permanently denied, open app details/notification settings. Without it automatic switching is inactive while the preference remains on.
  - Android 13+: notification permission missing → button to request `POST_NOTIFICATIONS`. It is used for fallback switch prompts when one-tap switching is unavailable and for enable-helper/setup prompts. Without it those notifications cannot be posted, although a granted one-tap switch still works silently.
  - Helper IME not enabled → setup action.
- Small caveat text that some Bluetooth LE keyboards do not report connections in a way Android exposes to apps, so automatic switching is best-effort; the Switch icon always works. Link back to the in-app setup guide for permission and grant details.

#### C. Hardware layouts

- **Layout 1** (required, default English (US)): dropdown with the 8 catalog entries. Each entry shows language and variant.
- **Layout 2** (initially “Not set”): dropdown excluding the layout chosen in slot 1. Once set, layout switching becomes available. Typing still works with only Layout 1, using slot 1.
- **Use a third layout** toggle (off by default). When enabled, shows **Layout 3** with “Not set” initially and excludes already-used choices. If it is enabled but unset, only configured layouts participate in cycling.
- Current active slot/layout shown as read-only status, updated live if the hardware switch key changes it while Settings is open.
- Changing a layout in the active slot updates typing immediately. Clearing slot 2, causing fewer than two configured layouts, forces the switch preset to Disabled and resets active slot to 1.
- No locale autodetection and no custom layout editor.

#### D. Language-switch key

- Fixed dropdown: **Disabled (default)**, **Caps Lock**, **Right Alt tap**, **Alt + Shift**, **Ctrl + Space**.
- Disabled control with explanation while fewer than two layouts are configured.
- Helper text per selection (see section 3.5), including reserved-chord and Caps-Lock-repurposing caveats.
- No key-capture screen, no arbitrary combinations, no “suppress toast” option.

No save button: all settings persist immediately. No extra settings for sounds, key repeat, detection delay, device IDs, notifications style, or customization.

### 3.4 Automatic Bluetooth switching

The preference is stored as `auto_switch_bluetooth`, default **true**, and is evaluated only when Bluetooth permission is granted and the broadcast qualifies as a keyboard. Direct permission is not required for the preference to be on, but changes what the app can do.

#### Connect event

A qualifying keyboard-class `ACTION_ACL_CONNECTED` arrives:

1. Ignore entirely if automatic switching is off, `BLUETOOTH_CONNECT` is not granted, or the device is null or not keyboard-class.
2. Record the device address as the active Bluetooth keyboard (last-connected model) and cancel any disconnect prompt notification.
3. If the helper IME is not enabled: if notifications are permitted, post an “Enable the helper keyboard to switch automatically” notification that opens Settings; stop. If notifications are not permitted, do nothing visible. Never modify the enabled-IME list itself.
4. If the helper is already the default IME: no keyboard switch; the connection remains recorded.
5. Otherwise:
   - With working direct permission: remember the current phone keyboard, switch the default to the helper, and show no notification or background Toast. This is the fully automatic path.
   - Without direct permission or if the direct write fails: post a notification “Bluetooth keyboard connected” / “Tap to switch to the hardware keyboard helper.” Its immutable PendingIntent opens the Switch entry with the explicit target **helper**. The entry switches directly if permission has since been granted, otherwise it opens the system picker. If notifications are denied, no prompt is possible.

#### Disconnect event

A keyboard-class `ACTION_ACL_DISCONNECTED` arrives:

1. Ignore if automatic switching is off, permission is missing, the device is null, or the address is not the recorded active keyboard. Non-keyboard devices are ignored.
2. Clear the recorded active keyboard and cancel any connect prompt.
3. If the helper is not currently the default IME, stop; there is nothing to restore.
4. Otherwise try to restore the remembered internal IME if still enabled, else the first enabled non-helper IME.
   - With working direct permission: switch silently and clear any stale prompt.
   - Without direct permission or after failure: post “Bluetooth keyboard disconnected” / “Tap to switch back to your phone keyboard,” targeting the Switch entry with explicit target **internal**. If no other enabled IME exists, the notification directs the user to enable another keyboard in system settings.
   - If notifications are denied, no prompt is possible; the user can still use the launcher Switch icon.

Tapping a prompt or successfully switching cancels the relevant notifications. Notifications use one fixed channel, “Bluetooth keyboard switching”, and replaceable IDs, so repeated events do not accumulate.

#### State and edge rules

- **Single active keyboard model:** the most recently connected keyboard owns the recorded address. Connecting a second keyboard updates it and still switches to the helper; disconnecting the first is ignored; disconnecting the second triggers restore. This avoids false reverts while keeping state minimal. Multiple simultaneous keyboards are a documented simplification.
- **Already-helper state:** if the user had activated the helper manually while a Bluetooth keyboard is connected, a qualifying connect records that keyboard and a disconnect can still restore the phone keyboard, preventing a keyboard-less helper state.
- **Manual override:** if the user manually switches back to the phone keyboard while the Bluetooth keyboard remains connected, the app does nothing further until the next qualifying connect. Reconnecting the keyboard triggers auto-switch again because the preference is on.
- **Turning the preference off:** cancels pending automatic-switch prompts and stops all automatic switching, but does not change the currently active IME. Turning it back on does not scan for already-connected devices; the next connect/disconnect event drives it.
- **Helper not enabled:** connect is recorded but no switch happens; a notification can guide setup if allowed.
- **Boot:** a `BOOT_COMPLETED` receiver clears the recorded active-keyboard address and cancels stale automatic-switch notifications. It performs no IME switch. After boot, the next qualifying connect re-enables automation. This avoids stale state across reboots; the tiny race between boot completion and keyboard auto-reconnect is accepted.
- **Background execution:** the receiver performs only permission checks, preference updates, a secure-setting write, and notification posting; it never launches an Activity. User taps launch the transparent Switch entry.
- **No Toast from background:** Android 12+ restricts background Toasts; notifications are the fallback. Direct automatic switching is silent.

### 3.5 Language-switch presets

Matching uses physical scan codes and the IME's owned modifier state, not the character produced by the layout. The key's produced character must never depend on whether another layout is active.

| Preset | Trigger | Behaviour and caveats |
|---|---|---|
| Disabled | — | Caps Lock keeps its normal helper-owned toggle. No layout cycling. Default. |
| Caps Lock | Caps Lock scan code (58) initial press | Cycles once; auto-repeat and matching key-up are consumed. **Caps Lock is repurposed:** it no longer toggles caps while this preset is selected; capitals remain available with Shift. Helper caps state is reset when this preset is selected. |
| Right Alt tap | Right Alt / AltGr scan code (100) release | While held, Right Alt produces AltGr characters as usual. It cycles only on a pure tap: press and release with no other key, modifier, or repeat in between. If another key is pressed while held, no switch; that key uses AltGr mapping. |
| Alt + Shift | Left Alt (56) plus either Shift (42 or 54) | Modifier-only chord. Fires once when both are held with no other modifier. Consumes all modifier input; non-modifier keys are swallowed until both chord modifiers are released so no stray shortcut or character leaks. Right Alt + Shift never triggers. |
| Ctrl + Space | Space (57) with left or right Ctrl (29 or 97) held, no Alt/AltGr/Shift/Meta | Fires on Space initial press; consumes Space down, repeat, and up. Ctrl remains helper-owned and is released normally. May be reserved by Android as a layout shortcut or by apps (for example editor autocomplete); the settings helper text warns, and the user can choose another preset. |

On every successful cycle: cancel any pending dead key, advance to the next non-empty active slot in ascending slot order and wrap around, persist the active slot, load that layout table, and show a short Toast naming the layout (for example “Layout: German (QWERTZ)”). Repeated switch events are ignored. Switching requires at least two configured active layouts; otherwise the preset cannot be selected.

### 3.6 Layout cycling

- Active lists are computed from slot 1, slot 2, and slot 3 only when the third-layout toggle is on and the slot is set. Empty/unset slots are skipped.
- With two layouts: 1 → 2 → 1. With three: 1 → 2 → 3 → 1.
- The active slot survives restarts and process death. If it becomes invalid after a settings change, it resets to slot 1.
- Changing the layout assigned to the current slot takes effect on the next key event using the new table. Pending dead-key state is discarded when settings change.
- If slot 1 is the only configured layout, typing uses it; switching is unavailable and the preset is Disabled.

## 4. Architecture and runtime design

### 4.1 Components

| Unit | Responsibility |
|---|---|
| Helper IME service | InputMethodService hosting the key engine; owns modifier/Caps state, switch preset matcher, dead-key composition, and active layout loading; listens for preference changes; creates no input view |
| Switch activity | Transparent launcher/notification entry; resolves an explicit or toggle target through the switch controller; shows Toast or invokes picker; finishes |
| Settings activity | Compose UI, setup/status, permission actions, layout/slot/switch-key editing, automatic-switch toggle |
| Switch controller | Pure orchestration for IME enablement, canonical IDs, target selection, direct secure-setting write, last-internal tracking, and fallback results |
| Setup guide content | Offline, package-aware guide text and troubleshooting shown in Settings; command copy uses the clipboard and the real application ID; no network, browser, or external helper app required |
| Bluetooth receiver | Manifest receiver for qualifying ACL connect/disconnect events and boot reset; delegates to the Bluetooth automation policy |
| Bluetooth policy | Pure decision logic: preference/permission gating, device classification input, active-address state, direct-vs-notify outcome |
| Notification helper | Channel creation, connect/disconnect/setup notifications, PendingIntent construction, cancellation |
| Layout catalog | Static metadata for the 8 layouts plus read-only generated tables; lazy parsing and caching |
| Key engine | Hardware event filtering, modifier tracking, switch-preset matching, layout glyph/dead-key resolution, commit, pass-through, focus reset |
| Preferences store | Typed access to one SharedPreferences file, validation/clamping on read, change notifications |

No broadcast receiver for USB, no services other than the IME, no background workers, no dependency-injection framework, no database, no navigation library, no network stack, and no analytics.

### 4.2 Persistent state

One preferences file, written by Settings and the IME/receiver. SharedPreferences listeners propagate live changes because all components run in the same app process.

| Key | Type / default | Rules |
|---|---|---|
| Schema version | integer, 1 | Reserved for future migrations |
| Layout slot 1 | string, `en_us` | Unknown/empty converts to `en_us` |
| Layout slot 2 | string, empty | Empty means not set; must differ from slot 1 |
| Third layout enabled | boolean, false | Hides/excludes slot 3 when false |
| Layout slot 3 | string, empty | Must differ from slots 1 and 2 when active; ignored when third toggle is off |
| Active layout slot | integer, 1 | Clamped to the first configured active slot |
| Switch preset | enum, `disabled` | Valid values: disabled, caps lock, right-alt tap, alt+shift, ctrl+space. Treated as disabled when fewer than two layouts are configured |
| Auto switch Bluetooth | boolean, true | Default on; persists even if permissions are missing |
| Last internal IME | string, empty | Canonical component ID of the last non-helper default IME observed by the switch controller |
| Active Bluetooth keyboard address | string, empty | Last qualifying connected keyboard address; cleared on matching disconnect and on boot |

Validation happens on every read: invalid layout IDs fall back safely; duplicate active slots keep the first and clear later duplicates; active slot is clamped; invalid enum values become Disabled. The IME saves the active slot synchronously on switch and uses asynchronous writes elsewhere. No typed text, key history, or device content is stored.

### 4.3 IME key engine

#### Event acceptance and modifier ownership

- Handle key down, key up, and multiple/repeat dispatch. Ignore virtual-keyboard events (virtual device or device ID below zero). Accept real hardware keyboard events routed to the IME; do not distinguish Bluetooth from USB at this layer.
- Use the physical scan code as key identity for modifiers, presets, and layout lookup. If scan code is zero in a repeat event, reuse the original down event's scan code stored for that key code/device. If no scan code can be established, pass the event through unchanged.
- The helper consumes and owns the modifier keys it tracks: left/right Shift (42, 54), left/right Ctrl (29, 97), left Alt (56), right Alt/AltGr (100), left/right Meta (125, 126), and Caps Lock (58). It maintains its own pressed state and does not rely on apps receiving standalone modifier events.
- For non-consumed keys that pass through, return false with the original event, which carries the system meta state so selection, copy/paste, Ctrl/Alt shortcuts, and Alt+Tab-style system handling keep working. Effective modifier state for layout lookup merges owned state with event meta flags so a missed modifier-down does not create a stuck modifier; a modifier-up clears its state. All transient state resets on input start/finish, focus loss, and service destruction.
- Caps Lock latch is helper-owned when it is not the switch preset: initial press toggles it once, repeats are ignored, and the key is consumed. It is not derived from the system's Caps Lock flag, avoiding double toggling. The physical Caps Lock LED/system lock state is not synchronised (accepted limitation). When Caps Lock is the switch preset, it only cycles layouts and the latch stays off.
- Consumed keys are tracked per device and scan code across down/multiple/up so only the matching up is swallowed; state clears on focus loss so a missed up cannot leak forever.

#### Processing order on a key-down or repeat

1. **Modifier key:** update owned state; ignore repeats. Caps Lock is special: when the Caps Lock preset is active, do not toggle the caps latch here; step 2 handles it. Otherwise the initial Caps Lock press toggles the latch. Every tracked modifier key is consumed while the helper is the active IME.
2. **Switch preset:** evaluate the matcher (section 3.5) before any mapping. Suppress repeats. Caps Lock, Alt + Shift, and Ctrl + Space trigger on key down and cycle immediately (section 3.6). Right Alt is consumed on down as an AltGr modifier and only cycles on key up if it remained a pure tap. Mark consumed and stop switching logic for that event either way.
3. **Chord lockout:** if Alt+Shift has triggered and either required modifier remains held, consume non-modifier keys until both are released.
4. **Pending dead key with Backspace or Space:** Backspace on initial press is consumed and cancels the pending dead key without deleting text; subsequent Backspace events pass through natively. Space on initial press is consumed and commits the dead key's spacing glyph only, with no extra space; its repeat and up are consumed.
5. **Shortcut pass-through:** if Ctrl or Meta is held, or only left Alt is held (not right-Alt AltGr), cancel any pending dead key with no output, then let the original key pass through so apps and Android handle shortcuts. Layouts are not consulted. Cap/Hangul emulation is not added.
6. **Layout lookup:** find the row for the scan code in the active table.
   - No row → if a dead key is pending, commit its spacing glyph and clear it; then return false and let Android/app handle the key natively (Enter, Tab, arrows, Delete, Escape, F-keys, volume, etc., unless already handled above).
   - Row present → resolve the glyph cell for owned Shift, owned AltGr, and caps latch. Ctrl/left Alt/Meta are not part of glyph selection.
7. **Dead-key cell:** on initial press (repeats ignored), if a dead key is already pending, commit its spacing form, then store the new pending dead key. Consume. No text is committed yet.
8. **Printable cell:**
   - Resolve text as a UTF-16 string (supports single code points, supplementary code points, and explicit multi-unit outputs).
   - If no dead key is pending, commit the text with `InputConnection.commitText` and consume. Repeated down events commit repeated glyphs. Handle multiple/repeat counts only when the platform delivers them that way.
   - If a dead key is pending, compose per section 4.4, commit the result, clear pending state, and consume.
   - If no input connection exists, do not crash; return false so the event is not silently lost.
   - A row that exists but has no glyph for the selected AltGr/Shift combination is consumed with no output; the generator should populate every defined combination so this is exceptional.
9. **Up event:** first give the preset matcher the key-up transition. A pure Right Alt tap performs the layout cycle here, then consumes and clears the key. For all other keys, if this device/scan code was consumed on down, consume and clear; otherwise return false. No characters are ever committed on key up.

System-reserved events may never reach step 1; that is expected.

### 4.4 Layout table selection and dead keys

Each layout table row is keyed by Linux evdev scan code and stores eight resolved cells: Caps off/on × Shift off/on × AltGr off/on. A cell is absent, literal text, or a dead-key reference. This pushes layout-specific capitalisation behaviour (AZERTY number row, Caps+Shift, AltGr+Caps) into generated data rather than runtime rules.

- **Modifier selection:** Shift and AltGr come only from helper-owned states. Left Alt, Ctrl, and Meta trigger pass-through and never select columns.
- **Caps:** the caps latch selects the Caps-on side of the table. Caps Lock does not affect navigation or shortcut pass-through.
- **Precomputation:** generator output for each key is checked against expected tables for all eight states. The runtime does a single lookup and returns text/dead/none.
- **Dead-key definitions:** each dead key has one or more combining marks and a spacing fallback glyph (for example, spacing circumflex). Compositions are explicit in generated data: pending dead key + base text → output text. The generator derives them from Unicode composition (NFC-style base + marks) plus explicit layout exceptions, and tests every entry. No reliance on runtime normalisation libraries is required.
- **Composition rules:**
  - Dead key + printable that has a composition → commit the composed text.
  - Dead key + space → commit the dead key's spacing glyph only; consume the space, no extra trailing space.
  - Dead key + another dead key → commit the first spacing glyph, keep the second pending.
  - Dead key + non-composing printable → commit spacing glyph followed by the printable.
  - Backspace → cancel pending, no deletion (consumed once).
  - Non-printable key that passes through natively (Enter, Tab, arrows, Delete, Escape, F-keys) → commit spacing glyph, clear pending, then let the key act.
  - Switch preset/chord, layout-settings change, Ctrl/Alt/Meta shortcut pass-through, input finish, focus loss, hiding, or service destruction → cancel pending with no output.
  - Space with a pending dead key is handled as its own case (consume and commit only the spacing glyph), so the normal no-row pass-through for Space never adds an extra space.
- Dead-key state and consumed-up state are transient; only the layout slots, active slot, and caps latch persist as described. No composing region is placed in the editor, so text is committed atomically and cursor movement cannot split a pending accent.

### 4.5 Switch controller and direct switch procedure

The same controller serves the Switch activity, notification actions, and Bluetooth receiver. Callers supply availability inputs and receive explicit results; only Activity callers render Toasts or open the picker.

1. Resolve the helper IME's canonical component ID and compare it to the canonicalised enabled IME list (`InputMethodManager.getEnabledInputMethodList`). Canonicalisation handles `.Service` versus fully qualified class names.
2. Read the current default IME from `Settings.Secure.DEFAULT_INPUT_METHOD`; canonicalise it.
3. Choose the target:
   - Requested helper / generic toggle while helper not active → helper.
   - Requested internal / generic toggle while helper active → remembered internal if still enabled, else first enabled non-helper keyboard.
   - If the requested target is already active, report no-change.
4. If direct switching is allowed: remember the current non-helper IME as internal when switching toward the helper; set `SELECTED_INPUT_METHOD_SUBTYPE` to none and write `DEFAULT_INPUT_METHOD` to the chosen canonical ID; read back; report failure on exception, missing target, or unchanged value.
5. If direct switching is unavailable or fails, report direct-unavailable/failure so the Activity opens the picker or the receiver posts a notification.
6. Never modify `ENABLED_INPUT_METHODS`; the user enables the helper and any other IME through Android's UI. The app cannot enable itself without extra privileged writes, and choosing not to do that keeps setup predictable.

### 4.6 Bluetooth receiver and policy

- **Manifest receiver:** ACL connected/disconnected actions (keyboard filter as in section 2.3). A boot receiver handles `BOOT_COMPLETED` only to clear the active-address preference and cancel stale notifications. Both are exported for protected system broadcasts, validate the action and null extras, and are safe against spoofing because these are protected system broadcasts; PendingIntents use immutable flags and explicit components.
- **Receiver fast path:** return immediately unless automatic switching is on, Bluetooth permission is granted, and the event's device is keyboard-class (for disconnect, also accept the address equal to the stored active keyboard). No Activity launches, no long work.
- **Pure policy:** device classification/address extraction and the connect/disconnect decisions live in a pure policy layer so they can be unit-tested without Android Bluetooth. The policy receives booleans for preference, permission, helper enabled, direct available, and current-is-helper, plus the current event; it returns one of: switch to helper, switch to internal, notify connect prompt, notify disconnect prompt, notify enable-helper, no-op, or clear/cancel.
- **Notifications:** channel “Bluetooth keyboard switching” at default importance; three explicit PendingIntent targets: open Settings for “enable helper”, Switch activity targeting helper, Switch activity targeting internal. All are auto-cancel and immutable. Notification permission is requested only as needed; if denied, the receiver silently cannot prompt and Settings shows the status row.
- **Direct automatic switching:** uses the controller from the receiver context. A background secure-settings write needs no Activity and works with the granted permission. If it fails, post the prompt notification.
- **State update:** connect sets the active keyboard address even when no switch is possible, so a later disconnect can be recognised. Disconnect clears it when it matches. Notification helper cancels opposite prompts on each event.

### 4.7 IME lifecycle and no-soft-keyboard behaviour

- The IME declares no input view and no candidates view, has no UI layout, and overrides fullscreen evaluation to false. Mirror the original's approach of keeping input-view evaluation permissive while never creating a view; verify on device that hardware keys are still delivered and no window or blank soft-keyboard area appears. If a blank panel appears, switch the evaluation override to false and re-verify key delivery before proceeding.
- `onStartInput` / `onFinishInput` and focus/editor changes clear pending dead key, consumed-down set, modifier states, chord lockout, and right-Alt tap candidate. Caps latch and active layout survive. No composing text is active in the editor.
- Preference listener: layout slot changes, active slot changes, and switch-preset changes reload the active table/state immediately and clear transient key state. If the active layout ID changed, the old table is dropped from the cache only if unreferenced.
- InputConnection writes: `commitText` only; no key-event synthesis for characters, avoiding feedback loops. Functional keys are passed back with return false rather than re-injected, keeping Android's native editing, selection, and accessibility behaviour for those keys.
- No logs containing characters, scan-code streams, or editor text; crash handling must not dump input.

## 5. Layout catalog and data pipeline

### 5.1 Catalog

All eight source files are in AOSP `packages/InputDevices/res/raw` and carry Apache-2.0 headers. Use a pinned AOSP revision and copy the licence/NOTICE attribution into the repository and app's third-party notices.

| Catalog ID | Display label | AOSP source file | Notes |
|---|---|---|---|
| `en_us` | English (US) | `keyboard_layout_english_us.kcm` | Default layout; base and Shift |
| `en_gb` | English (UK) | `keyboard_layout_english_uk.kcm` | Includes UK-specific keys and AltGr symbols |
| `de_de` | German (QWERTZ) | `keyboard_layout_german.kcm` | Z/Y swap, umlauts, dead accent keys, AltGr |
| `fr_fr` | French (AZERTY) | `keyboard_layout_french.kcm` | AZERTY positions, dead accents, AltGr |
| `ru_ru` | Russian | `keyboard_layout_russian.kcm` | Cyrillic layout, AltGr where defined |
| `uk_ua` | Ukrainian | `keyboard_layout_ukrainian.kcm` | Ukrainian Cyrillic layout, AltGr where defined |
| `bg_bds` | Bulgarian (BDS/Typewriter) | `keyboard_layout_bulgarian.kcm` | Traditional Bulgarian PC order |
| `bg_phonetic` | Bulgarian (Phonetic) | `keyboard_layout_bulgarian_phonetic.kcm` | Phonetic Cyrillic order |

The user-facing names are fixed labels, not auto-detected from the device locale. The generator and tests must confirm that the two Bulgarian files match the advertised BDS/Phonetic variants; rename labels if AOSP's variant naming differs.

### 5.2 Build-time generator

A small development-only generator (not shipped in the APK) converts AOSP key-character-map definitions into compact, scan-code-indexed tables:

1. Read the pinned AOSP file; record source name and commit in metadata and notices.
2. Resolve its scan-code-to-key-code remappings and key definitions into every supported state: base, Shift, Caps, Shift+Caps, AltGr, AltGr+Caps, AltGr+Shift, AltGr+Shift+Caps. Expand Unicode escapes and multi-codepoint outputs. Follow the KCM fallback semantics so absent modifiers resolve exactly as the source intends.
3. Identify dead-key outputs (combining marks), assign each a dead-key ID, record its spacing fallback, and generate explicit composition entries from base + combining sequence, adding exceptions/overrides where Unicode composition is insufficient.
4. Emit one compact read-only table per layout plus shared metadata: scan code rows with eight cells, dead-key definitions and compositions. A validated line-oriented or binary format is fine; no parser library is needed and no code generation into app logic is required. Generated data is checked in so app builds do not need AOSP sources or network access.
5. Emit a provenance note and Apache-2.0 NOTICE. No data or identifiers are taken from the paid APK.

### 5.3 Golden validation

Check generated output against independently written expected fixtures for every layout and all eight modifier/caps states. At minimum include known distinguishing cases per layout (QWERTZ Z/Y, AZERTY top row and letter positions, Cyrillic rows and case pairs, dead-key compositions, AltGr symbols, Caps interactions) plus full-table snapshots. Any layout that cannot be derived cleanly from the AOSP source gets a hand-authored, openly licensed correction with its own fixture; the original APK's raw tables are never used as either input or expected output.

## 6. Android packaging and implementation structure

### 6.1 Manifest components and permissions

| Item | Purpose / export | Permission notes |
|---|---|---|
| Helper IME service | Declares `android.view.InputMethod`, metadata for the IME XML, and BIND_INPUT_METHOD permission | No input view; optional system settings link to the app's Settings screen |
| Switch activity | Launcher + notification target; transparent, no history, excluded from Recents | Exported for launcher/notification; treats incoming target extra as a hint and validates state |
| Settings activity | Launcher; single instance | Exported launcher entry |
| Bluetooth automatic-switch receiver | Manifest receiver for Bluetooth ACL connected/disconnected | Exported for protected system broadcasts; validates action/class/extra |
| Boot reset receiver | Manifest receiver for boot completed | Clears active Bluetooth keyboard address and cancels stale auto notifications |
| No receivers/services for USB, scanning, pairing, accessibility, overlays, or foreground work | — | — |

| Permission | When needed | Request / grant path | Failure behaviour |
|---|---|---|---|
| `WRITE_SECURE_SETTINGS` | One-tap silent switch and silent automatic switching | Declared in manifest; cannot be requested at runtime; one-time ADB grant to the app package, described in Settings | Picker for switch icon; notification prompt for automatic switching |
| `BLUETOOTH` (max SDK 30) | Android 10–11 automatic detection | Install-time legacy permission | Without it (not applicable on stock 10–11) auto detection inactive |
| `BLUETOOTH_CONNECT` | Android 12+ automatic detection | Runtime “Nearby devices” permission requested from Settings when auto is on | Preference stays on but auto detection is inactive; Settings shows permission-needed state and app-settings link after denial |
| `POST_NOTIFICATIONS` | Android 13+ prompts for automatic Bluetooth switching: fallback switch prompts and helper-not-enabled/setup prompts | Runtime permission requested from Settings when automatic switching is on | Prompts cannot be posted; direct silent switching still works if granted; manual Switch icon works |
| `RECEIVE_BOOT_COMPLETED` | Clear stale Bluetooth active-keyboard state after reboot | Install-time normal permission | Stale address risk only |

Do not request `BLUETOOTH_SCAN`, location, camera, microphone, contacts, storage, internet, accessibility, overlay, or `QUERY_ALL_PACKAGES`. Declare Bluetooth hardware as not required so the app installs on devices without it. Runtime permission education must be inline and explicit; never loop permission dialogs.

### 6.2 Platform and dependencies

- Single Gradle module, Kotlin, minimum SDK 29, compile/target SDK on the current stable installed SDK (API 36 is available; choose the latest stable at implementation time).
- Compose with Material 3 and activity-compose; lifecycle-aware state collection for settings. Standard AndroidX core for permission/activity results. No AppCompat, Fragment, Navigation, Room, Hilt/Koin, WorkManager, Retrofit, analytics, or third-party layout parser.
- Platform APIs directly: InputMethodService, InputConnection, KeyEvent, InputMethodManager, Settings.Secure, BluetoothAdapter/BluetoothDevice/BluetoothClass, NotificationManager, PendingIntent, SharedPreferences, assets/resources.
- Release build with R8 shrinking/resource shrinking. No reflection-based libraries, so manifest components are retained naturally.
- Suggested package layout inside the single app module: data/preferences, layout catalog and generated assets, ime engine and presets, switch controller, bluetooth policy/receiver/notifications, settings UI, shared platform helpers. Pure policy and engine classes stay free of Android UI types to keep JVM tests fast.

### 6.3 Visual assets

Two distinct adaptive launcher icons (foreground, background, monochrome) with matching round icons. Switch glyph versus settings glyph. Material 3 dynamic/light/dark theming inside Settings; no custom illustration, onboarding pages, or marketing UI.

## 7. Implementation sequence

Each phase must end with its tests/checks passing before the next begins.

1. **Skeleton and manifest contract:** single-module Kotlin/Compose app, min SDK 29, two launcher activities with icons, IME service declaration/metadata, permissions and placeholder receivers. Exit: debug build installs, two launcher icons appear, Settings opens, IME appears in Android's keyboard list and can be enabled/selected, and no soft input view appears while active.
2. **Preferences and settings state:** validated preference store, layout/slot/switch/Bluetooth-auto fields, live updates, Compose sections with status/permission actions (switching/permissions can initially report unavailable). Exit: state transitions and validation tests pass; editing layouts cannot create duplicates or an invalid active slot.
3. **Layout data pipeline:** generator, eight generated tables, notices, golden fixtures. Exit: every golden table and dead-key composition fixture passes; no table data comes from the old APK.
4. **IME engine:** event filter, modifier/caps ownership, complete mapping, dead-key composition, pass-through, key-up consumption, focus reset, switch preset matcher, cycling, toast. Exit: engine unit tests pass; on a real Bluetooth keyboard, all eight layouts and presets behave in a standard editor (see section 8).
5. **Switching controller, Switch entry, and in-app setup guide:** canonical IME detection, direct secure-setting write/read-back, remembered internal IME, picker fallback, explicit targets, Toasts, transparent activity, notification actions. Build the complete offline Setup guide: comparison table, enable-keyboard instructions, permission explanations, USB and wireless ADB walkthroughs with the real package ID and copy buttons, verification/recheck, revocation, and troubleshooting. Exit: direct and non-direct flows pass tests; no wrong-direction toggles from stale prompts; a tester who has never seen the project can complete setup using only the in-app guide.
6. **Automatic Bluetooth switching:** permissions UI, ACL receiver, pure automation policy, active-keyboard state, notifications, boot reset, toggle default on. Exit: policy unit tests pass; real-device connect/disconnect tests pass for the target keyboard in direct, prompt, denied-permission, and auto-off modes.
7. **Hardening and acceptance:** accessibility labels and touch targets, edge-case bugs, remove debug code, run final matrix and acceptance checklist, produce release build.

## 8. Verification and acceptance

### 8.1 Automated tests

- **Layout data:** golden tests for all eight layouts × supported scan codes × eight Caps/Shift/AltGr states; dead-key spacing and composition; KCM fallback states; Cyrillic case pairs; AltGr symbols; AZERTY/QWERTZ placement.
- **Engine logic:** modifier ownership across down/up/repeat/focus loss, merged event meta state, Caps latch and Caps conflicts, switch presets (pure tap vs AltGr use, chord order, extra modifiers, repeat suppression, chord lockout, Ctrl+Space with extra modifiers), cycling with empty/disabled third slot, duplicate-slot validation, consumed-up matching, pending dead key flush/cancel rules, pass-through for Ctrl/Alt/Meta/navigation.
- **Switch controller:** canonical IDs, direct success, direct write rejected/unchanged, security exception, helper disabled, no internal keyboard, stale remembered IME disabled, fallback selection, explicit-target no-ops, last-internal persistence.
- **Bluetooth policy:** auto off, permission missing, non-keyboard device, keyboard connect/disconnect, duplicate connect, non-matching disconnect, multi-keyboard last-connected behaviour, helper already active/disabled, direct vs notify, notification-denied, boot reset, stale prompts.
- **Settings UI:** validation and immediate-save behaviour, default values, toggle interactions, disabled switch selector under two layouts, permission status rendering, setup-guide rendering and expand/collapse defaults, package-ID substitution in every copyable command, copy actions, status refresh on resume and manual recheck, and presence of basic/full comparison, permission explanations, revocation, limits, and troubleshooting content.

### 8.2 Real-device checks

Bluetooth HID delivery and real keyboard scan-code behaviour must be validated on physical hardware; an emulator can cover Compose UI, permission flows, and synthetic key logic but not Bluetooth keyboard detection. Use at least one real Android 10+ phone and an actual Bluetooth keyboard; cover an Android 12+ device for runtime permissions and an Android 13+ device for notifications.

- **IME and layouts:** enable/select helper, verify no soft keyboard, type with all eight layouts, Shift, Caps Lock, AltGr symbols, dead-key sequences and fallbacks, repeated characters, Backspace/Enter/Tab/arrows, Ctrl+C/V/A/Z and text selection, Alt shortcuts, Space, and unmapped keys. Test standard EditText, a chat app, Chrome address bar, WebView, a password field, and a Compose text field.
- **Switch presets:** every preset, repeats, pressing the trigger during normal typing, Right Alt as AltGr versus pure tap, Alt+Shift lockout and release, Caps Lock repurposing, Ctrl+Space reservation behaviour, switching among two and three layouts, Toast text, active slot surviving process death and reboot.
- **Switch icon:** direct toggle with ADB grant, both directions, remembered Gboard/other IME, remembered IME later disabled, only-helper-enabled case, picker fallback without grant, helper not enabled, system launcher transition/Toast, notification-target launches, no wrong-direction switch from stale prompts.
- **Automatic Bluetooth switching:** pair keyboard in system Settings, connect and disconnect with auto on/off; direct grant silent path; no grant with notifications allowed/denied; helper not enabled; helper active manually; hex key/mouse/headset connections do not trigger; multiple keyboards; Bluetooth turned off; reboot with stale state; BLE-only keyboard if available. **Record whether the actual target keyboard emits detectable keyboard-class ACL broadcasts.** If it does not, auto-switch is not delivered for that keyboard under the lean design and that must be reported rather than masked.
- **Permissions:** Android 12+ first-run Nearby devices request/denial/app-settings path; Android 13+ notifications request/denial; secure-setting grant/revocation while running; no unexpected Bluetooth scan/location prompts.
- **In-app setup guide walkthrough:** on a clean install, follow only the guide's text. Enable the helper keyboard, grant permissions, complete the USB ADB grant (and the Android 11+ wireless pairing/connect route), return and confirm automatic status update, run a switch, revoke and confirm fallback, then rerun the grant. Verify every command copies with the installed package ID, the guide works with no network, and the troubleshooting steps cover device unauthorized, adb not found, package not found, and an OEM grant refusal.
- **Accessibility/UI:** TalkBack labels and roles for every control, touch targets, contrast, large font/display size, dark mode, rotation, and immediate updates while Settings is open.
- **Privacy/security:** confirm no typed text or key sequences in logs, preferences, or backups; PendingIntents are immutable and explicit; receiver ignores non-qualifying events.

### 8.3 Acceptance checklist

- [ ] Android 10+ only; installs and runs on API 29 through current stable.
- [ ] Two distinct launcher entries: Switch (no app UI) and Settings.
- [ ] Switch icon toggles external/internal and shows Toast under the ADB grant; otherwise opens the system picker without claiming a switch.
- [ ] Settings selects two or three distinct layouts from the fixed eight-layout catalog; optional third works; active layout persists.
- [ ] Fixed switch presets Disabled, Caps Lock, Right Alt tap, Alt + Shift, Ctrl + Space work as specified; no capture UI.
- [ ] Automatic Bluetooth switching setting exists, is on by default, switches to helper on connect and back on disconnect when possible, and degrades to prompt/picker/no-op without permissions as specified.
- [ ] Detailed in-app setup guide is complete and offline: basic-versus-full comparison, helper-keyboard setup, layout/switch-key step, permission rationale, USB and wireless ADB steps with the real package ID and copy buttons, verification/recheck, revocation, troubleshooting, accepted limits, and no root/Shizuku/external-helper recommendation.
- [ ] A clean-install tester can reach full automatic switching using only the in-app guide, without the internet or undocumented steps, and can undo the grant.
- [ ] Pairing/connection is never performed by the app; no USB, scanning, pairing, or foreground service code exists.
- [ ] No soft keyboard while helper active; phone keyboard works after switching back.
- [ ] Dead keys, AltGr, Caps, shortcuts, and pass-through verified on hardware.
- [ ] No data collection, no network permission, no typed-content logging.

## 9. Risks and mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| No `WRITE_SECURE_SETTINGS` grant | No silent toggle; automatic switching becomes a prompt or no-op | Hybrid fallback; detailed in-app ADB guide with copyable package-specific commands, live status/recheck, basic-mode explanation, and troubleshooting; never fake success |
| User cannot complete ADB setup (no computer, locked OEM, or denied permission) | Only basic mode available | Guide explains no-computer and OEM cases honestly; basic mode remains fully usable with picker and notifications; no root/Shizuku workaround is suggested |
| OEM ignores direct secure-setting writes | One-tap path fails | Read-back validation; automatically use picker/notification |
| Outdated or incorrect setup instructions | User cannot enable automatic switching | Guide content is versioned with the app, tested on clean installs, uses the real package ID, and avoids external pages |
| BLE-only keyboard emits no qualifying ACL broadcast | Auto-switch does not fire; manual icon still works | Accepted limitation; stated in the in-app guide; test target hardware; manual icon remains available; keep receiver/class filter easy to extend if a public API appears |
| Bluetooth Class of Device is wrong/absent | Keyboard connect ignored | Filter by known keyboard classes plus stored-address matching on disconnect; document best effort |
| System/app reserves a preset (often Ctrl+Space) | Preset does not reach IME | Helper warning text; other presets; no silent failure beyond reserved key |
| Alt+Shift/Caps Lock collisions | Repurposed keys surprise users | Explicit behaviour and caveats in Settings; chord lockout; Disabled default |
| Dead-key edge cases | Wrong text or stray characters | Explicit generated composition tables and golden tests; fail-safe consume/no-output where no glyph exists |
| Sparse AOSP source or variant mismatch | Wrong layout output | Golden fixtures per layout; hand-authored Apache-compatible overrides where required; verify Bulgarian variant labels |
| Bluetooth listener wakes app unnecessarily | Battery/privacy concern | Return immediately when auto off/permission missing/non-keyboard; no polling or foreground service |
| Launcher/splash System UI | Brief splash despite transparent Switch activity | No in-app UI and immediate finish; document system-level limit; no fake suppression |
| Paid APK data/licence | Legal exposure | Never ship original raw tables or decompiled code; use AOSP Apache-2.0 data with notices |

## 10. Explicitly out of scope

USB keyboard detection/support, Bluetooth scanning/pairing/connection management, automatic switching triggered by USB, persistent foreground monitoring for BLE devices, layout auto-detection from locale, custom layout/string/shortcut editors, voice key, media/brightness/Wi-Fi/Bluetooth action keys, Hangul/Jamo composition, app-launch shortcuts, sticky modifiers, key sounds, repeat tuning, debug/test screens, root or Shizuku integration, in-app downloading/installing of ADB tools, theming beyond Material 3 defaults, cloud sync/backup, and any iOS/desktop target.
