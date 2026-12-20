# Privacy Policy

**External Keyboard Switcher**

Effective date: December 20, 2026

External Keyboard Switcher is an Android input method (keyboard helper) for external Bluetooth keyboards. This policy explains how the app handles information.

## Summary

- The app does not collect, transmit, sell, or share personal data.
- The app has no internet permission and contains no advertising, analytics, or crash-reporting SDKs.
- App settings and keyboard layouts are stored locally on your device.

## Information processed on your device

The app processes the following locally, only to provide its keyboard functions:

- **Keyboard settings:** selected layouts, layout slots, switch key, automatic switching setting, and last selected phone keyboard are stored in the app's private storage on your device.
- **Bluetooth keyboard connection details:** Android broadcasts Bluetooth connect/disconnect events. With Bluetooth permissions, the app reads the connected device's Bluetooth address and Bluetooth class to recognize keyboard connect/disconnect events, remembers the active Bluetooth keyboard address locally, and restores the previous keyboard. The app does not scan for devices, pair devices, or send this information anywhere.
- **Input method state:** with the optional `WRITE_SECURE_SETTINGS` permission granted by you through ADB, the app reads and writes Android secure settings for the default input method and its subtype to switch keyboards. It also reads the list of enabled input methods.
- **Notifications:** if you allow notifications, the app may post local prompts when a Bluetooth keyboard connects or disconnects without the optional ADB grant. These notifications are generated on your device.

## Data collection and sharing

The app does not collect personal data, does not share data with third parties, and does not transmit data over a network. The app does not request the internet permission. There are no user accounts.

## Permissions

- **Bluetooth / Nearby devices (`BLUETOOTH`, `BLUETOOTH_CONNECT`):** used to inspect connected Bluetooth devices and detect Bluetooth keyboards locally.
- **Notifications (`POST_NOTIFICATIONS`):** used for local switch prompts when direct switching is not authorized.
- **`WRITE_SECURE_SETTINGS`:** optional; granted by the user through ADB. Used to change the default keyboard directly and enable silent automatic switching.
- **`RECEIVE_BOOT_COMPLETED`:** used to clear stale Bluetooth connection state after a reboot.

No other permissions are requested.

## Data retention and deletion

Settings remain on your device until you clear the app's storage or uninstall the app. Uninstalling removes all locally stored app data. The app has no server-side data to delete.

## Children's privacy

The app is not directed to children under 13 and does not knowingly collect personal information from children.

## Changes

This policy may be updated if the app's behavior changes. The effective date at the top will be updated. The current version is always available at this URL.

## Contact

Questions about this policy can be sent through the project's issue tracker:

https://github.com/kkazakov/external-keyboard-switcher/issues
