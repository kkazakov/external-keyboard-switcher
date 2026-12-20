# External Keyboard Switcher

A lean, Android-only app for using **external Bluetooth keyboards** with the right layout and switching quickly between the hardware keyboard and your phone's on-screen keyboard.

It bundles a small input method (IME) for remapping hardware scan codes, a **Switch keyboard** launcher icon, a **Keyboard settings** launcher icon, a **Quick Settings tile**, and automatic switching when a Bluetooth keyboard connects or disconnects.

Requires **Android 10 (API 29) or newer**. No root, network access, analytics, accounts, or background daemon.

## Features

- **Hardware key remapping without a soft keyboard.** While active, the helper IME remaps hardware keys by scan code and lets navigation and shortcut keys pass through.
- **Eight built-in layouts:**
  English (US), English (UK), German (QWERTZ), French (AZERTY), Russian, Ukrainian, Bulgarian (BDS/Typewriter), and traditional Bulgarian (Phonetic, QWERTY → явертъ).
- **Two layout slots plus an optional third.** Layouts cycle in slot order; the same layout cannot be assigned to two slots.
- **Fixed language-switch key presets:** Disabled, Caps Lock, Right Alt tap, Alt + Shift, and Ctrl + Space.
- **Dead-key composition** (grave, acute, circumflex, tilde, diaeresis), Caps Lock and Shift handling, AltGr characters, and key-repeat handling.
- **Two launcher entries:**
  - **Switch keyboard** — an invisible toggle with a Toast. With the optional ADB grant it switches directly; otherwise it opens Android's system keyboard picker.
  - **Keyboard settings** — status, permissions, layout and switch-key settings, Bluetooth automatic switching, the Quick Settings tile instructions, and a full offline setup guide.
- **Bluetooth automatic switching (on by default).** When a Bluetooth keyboard connects, the helper becomes active; when it disconnects, the previous phone keyboard is restored. Silent switching requires the ADB grant; otherwise the app posts actionable notifications. A boot receiver clears stale connection state.
- **Quick Settings tile.** Labeled **Keyboard**, it highlights when the helper is active and toggles like the Switch keyboard icon. On a locked device it asks you to unlock first.
- **Optional active-layout status icon (off by default).** While the helper is active, a silent ongoing status-bar notification shows the current language code (`en`, `bg`, `de`, `fr`, `ru`, or `uk`). It updates when layouts cycle and disappears when another IME is active. Notification access is required.
- **Fully offline setup guide** inside Settings, with copyable ADB commands containing the real package name.

## How it works

```text
Bluetooth keyboard
       │  key events (scan codes)
       ▼
HelperImeService ──► KeyEngine ──► InputConnection (typed text)
       ▲                │
       │                └─ layout JSON assets + Caps/AltGr/Shift rules
       │
ImeController (default IME, direct switch via WRITE_SECURE_SETTINGS)
       ▲                  ▲
       │                  │
SwitchActivity    KeyboardSwitchTileService    BluetoothSwitchReceiver
(launcher icon)   (Quick Settings tile)       (ACL connect/disconnect)
```

| Component | Responsibility |
|---|---|
| [HelperImeService](app/src/main/java/com/kkazakov/externalkeyboardswitcher/ime/HelperImeService.kt) | Input method service; intercepts hardware keys, has no on-screen keyboard, feeds events to the engine and commits text. |
| [KeyEngine](app/src/main/java/com/kkazakov/externalkeyboardswitcher/ime/KeyEngine.kt) | Pure event/state engine: modifier and Caps Lock state, dead-key composition, repeats, pass-through rules, layout cycling and switch-key presets. |
| [ImeController](app/src/main/java/com/kkazakov/externalkeyboardswitcher/switching/ImeController.kt) | Resolves enabled/current IMEs, chooses the target, and performs a direct switch when `WRITE_SECURE_SETTINGS` is granted. |
| [SwitchActivity](app/src/main/java/com/kkazakov/externalkeyboardswitcher/SwitchActivity.kt) | Invisible launcher and notification target; toggles or falls back to the system picker and Toasts. |
| [KeyboardSwitchTileService](app/src/main/java/com/kkazakov/externalkeyboardswitcher/tile/KeyboardSwitchTileService.kt) | Quick Settings tile; updates state on listening and toggles in place or launches the fallback picker. |
| [BluetoothSwitchReceiver](app/src/main/java/com/kkazakov/externalkeyboardswitcher/bluetooth/BluetoothSwitchReceiver.kt) | Handles Bluetooth ACL connected/disconnected broadcasts for keyboard-class devices and applies the automatic-switch policy. |
| [PromptNotifications](app/src/main/java/com/kkazakov/externalkeyboardswitcher/notifications/PromptNotifications.kt) | Actionable prompts used when direct switching is unavailable and notifications are allowed. |
| [LayoutIndicator](app/src/main/java/com/kkazakov/externalkeyboardswitcher/notifications/LayoutIndicator.kt) | Optional active-only status-bar notification with a two-letter layout-code bitmap icon. |
| [InputMethodChangedReceiver](app/src/main/java/com/kkazakov/externalkeyboardswitcher/ime/InputMethodChangedReceiver.kt) | Refreshes or removes the indicator after switches made through Android's own IME picker. |
| [BootResetReceiver](app/src/main/java/com/kkazakov/externalkeyboardswitcher/bluetooth/BootResetReceiver.kt) | Clears stored Bluetooth keyboard state and prompt notifications after reboot. |
| [SettingsScreen](app/src/main/java/com/kkazakov/externalkeyboardswitcher/ui/SettingsScreen.kt) / [SetupGuide](app/src/main/java/com/kkazakov/externalkeyboardswitcher/ui/SetupGuide.kt) | Compose settings UI, permission actions and the offline setup guide. |
| [AppPrefs](app/src/main/java/com/kkazakov/externalkeyboardswitcher/data/AppPrefs.kt) | Single `SharedPreferences` store for layout slots, active slot, switch preset, Bluetooth settings and remembered internal IME. |
| [LayoutCatalog](app/src/main/java/com/kkazakov/externalkeyboardswitcher/data/LayoutCatalog.kt) / [LayoutTables](app/src/main/java/com/kkazakov/externalkeyboardswitcher/data/LayoutTables.kt) | Layout metadata and JSON asset loader. |

### Layout data

The JSON tables in [`app/src/main/assets/layouts`](app/src/main/assets/layouts) are generated by [`tools/generate_layouts.py`](tools/generate_layouts.py) from the AOSP `packages/InputDevices` KCM files and `Generic.kl` checked into [`tools/aosp-layouts`](tools/aosp-layouts). The Bulgarian (Phonetic) table uses [`tools/overrides/keyboard_layout_bulgarian_phonetic_traditional.kcm`](tools/overrides/keyboard_layout_bulgarian_phonetic_traditional.kcm): its primary states follow the traditional phonetic layout (QWERTY → явертъ; X → ь/ѝ; Caps Lock → Ь/Ѝ), while keeping the AOSP AltGr Latin/symbol fallbacks. Each key cell stores eight states in caps-off/on, AltGr-off/on, Shift-off/on order; dead keys are indexed into the file's `deadKeys` list and composed through `compose` pairs.

Regenerate after changing the source tables or generator:

```bash
python3 tools/generate_layouts.py
```

### Permissions

| Permission | Why | How it is granted |
|---|---|---|
| `WRITE_SECURE_SETTINGS` | Direct switching from the Switch icon, Quick Settings tile and Bluetooth events without system dialogs | Once via ADB; this is what enables the full automatic mode |
| `BLUETOOTH_CONNECT` (Android 12+) | Read keyboard class/address from Bluetooth connection broadcasts; never scans or pairs | Runtime permission in Settings |
| `BLUETOOTH` (Android 10–11 only) | Bluetooth detection on older releases | Install-time |
| `POST_NOTIFICATIONS` (Android 13+) | Actionable prompts and the optional active-layout status icon | Runtime permission in Settings |
| `RECEIVE_BOOT_COMPLETED` | Clear stale Bluetooth connection state after reboot | Install-time |

The app declares no `INTERNET` permission and requests no location, storage, contacts, camera, microphone, accessibility, overlay or package-query access.

## Setup on a device

1. Install the app from [Releases](../../releases) or build it locally.
2. Open **Keyboard settings** and tap **Open keyboard settings**. Enable **External Keyboard Switcher** under Android's on-screen / manage keyboards screen.
3. Allow **Bluetooth detection** (Android 12+) and **Notifications** (Android 13+) when prompted. These drive automatic Bluetooth switching and fallback prompts.
4. Choose Layout 1 and Layout 2 (and optionally enable Layout 3), then choose a language-switch key.
5. **Optional — enable full automatic mode:** grant `WRITE_SECURE_SETTINGS` once through ADB:

   ```bash
   adb shell pm grant com.kkazakov.externalkeyboardswitcher android.permission.WRITE_SECURE_SETTINGS
   ```

   The in-app setup guide contains copyable USB debugging, wireless debugging, verification, revocation and troubleshooting steps.
6. **Optional — add the Quick Settings tile:** edit your Quick Settings tiles and drag **Switch keyboard** into the active tiles. Its live label is **Keyboard**.
7. **Optional — show the active layout:** enable **Layout indicator** in Settings. It is off by default and shows `en`, `bg`, etc. only while the helper is active; allow notifications if Android asks.

Without the ADB grant, the switch icon and tile open Android's system keyboard picker, and Bluetooth connect/disconnect events post notification prompts instead of switching silently. The helper IME has no on-screen keyboard while active; use the Switch keyboard icon to return to your phone keyboard when no hardware keyboard is connected.

## Build and test

Requirements:

- JDK 17 or newer (tested with JDK 21)
- Android SDK with Platform 36 and matching build tools; configure `ANDROID_HOME` or a local `local.properties` (not tracked)
- Gradle is provided by the wrapper

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

Unit tests cover the key engine and generated layout assets (22 JVM tests):

- modifier, Caps Lock, AltGr, dead-key, repeat and pass-through behaviour;
- all five switch-key presets and cycling;
- all eight layout asset schemas, key positions and dead-key compositions.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Release signing

`assembleRelease` uses R8 minification and resource shrinking. To sign a release build, set these environment variables for the build invocation:

```bash
export RELEASE_STORE_FILE=/absolute/path/to/release.keystore
export RELEASE_STORE_PASSWORD='...'
export RELEASE_KEY_ALIAS='...'
export RELEASE_KEY_PASSWORD='...'
./gradlew :app:assembleRelease
```

When all four are present, the signed APK is `app/build/outputs/apk/release/app-release.apk`; otherwise the build produces an unsigned release APK. Keystores, passwords and local signing files stay outside the repository and are ignored by `.gitignore`. Verify a signed artifact with `apksigner verify --print-certs <apk>`.

## Project layout

```text
app/
  build.gradle.kts               Android app module, optional release signing env
  src/main/java/...              Kotlin sources (IME, engine, switching, Bluetooth, UI, tile)
  src/main/assets/layouts/       Generated layout JSON tables + AOSP NOTICE
  src/main/res/                  Manifest resources, icons, strings, IME metadata
  src/test/java/...              Key engine and layout asset JVM tests
tools/
  aosp-layouts/                  AOSP KCM and Generic.kl source files
  overrides/                     Project-local traditional Bulgarian phonetic KCM
  generate_layouts.py            Build-time layout JSON generator
docs/
  implementation-plan.md         Design rationale and reverse-engineering notes
gradle/, gradlew, gradlew.bat    Gradle wrapper
```

## Known limitations

- **Silent switching is privileged.** Android does not allow a normal app to set the default IME. The optional ADB `WRITE_SECURE_SETTINGS` grant is required for one-tap direct switching and silent Bluetooth switching; otherwise the app falls back to the system picker or notifications. Some OEM builds block this grant; the in-app guide covers troubleshooting.
- **Bluetooth detection is best-effort.** It relies on Bluetooth ACL connected/disconnected broadcasts and a keyboard Bluetooth class. Bluetooth LE-only keyboards that do not emit these broadcasts are not auto-detected; they still work after selecting the helper manually.
- **Bluetooth and USB keyboards cannot be distinguished** at the input-device layer. USB keyboards are not a feature, but they are remapped while the helper IME is active.
- **No pairing, scanning or connection management.** Pair and connect keyboards in Android Bluetooth settings.
- **The layout indicator uses a notification.** Android does not expose a public arbitrary status-bar icon API; the optional indicator is an ongoing, silent, low-importance notification and therefore needs notification access. It is not a foreground-service icon.
- **Layouts and presets are fixed.** The app ships eight layouts and five switch presets; there is no custom key capture or layout editor.
- **No on-screen keyboard.** While the helper is selected there is no soft input view; use the Switch keyboard icon to return to the phone keyboard.
- A small number of key chords may be reserved by Android or an app before reaching the IME; choose another switch preset if a chord does not cycle layouts.

## Data attribution

Keyboard layout JSON assets are generated from Android Open Source Project `packages/InputDevices` keyboard layout files and `Generic.kl`, and from the project-local traditional Bulgarian phonetic override derived from AOSP's Bulgarian phonetic file. All are provided under the Apache License 2.0. See [`app/src/main/assets/layouts/NOTICE.txt`](app/src/main/assets/layouts/NOTICE.txt) for source paths and details. AOSP is not affiliated with this project.
