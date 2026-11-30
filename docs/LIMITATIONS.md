# Known limitations and possible bypasses

AppLock is a *deterrent against casual access* by someone who holds your unlocked phone for a
minute. It is **not** protection against a determined attacker, a rooted device, or someone with
physical access and time. Read this list before relying on it.

## A. Ways to bypass or switch off AppLock

| # | Bypass | Why it works | Mitigation |
|---|--------|--------------|------------|
| 1 | Disable the accessibility service in system Settings | An accessibility service is switched on/off by the OS, not by the app. Nothing inside AppLock can prevent this. | **Lock the system "Settings" app** inside AppLock (it is in the list). Also keep a normal device screen lock. |
| 2 | Force-stop or uninstall AppLock (Settings > Apps, long-press icon, `adb`) | AppLock is not a device administrator (that would add a heavy extra permission). | Lock "Settings" and the package installer app; disable USB debugging. |
| 3 | Reboot into **safe mode** | Safe mode disables all third-party apps, including this service. | Device-level: secure the power menu / keep a screen lock. Cannot be fixed by an app. |
| 4 | `adb shell` / USB debugging with an authorised computer | `adb` can disable services, clear data (`pm clear`), or launch apps directly. | Turn USB debugging off. |
| 5 | **Clear AppLock's data** (Settings > Apps > AppLock > Storage) | This deletes the password hash and the lock list. | Lock "Settings". Note: nothing leaks, but protection is gone. |
| 6 | Root / custom ROM | Root can read the private hash file and brute-force it offline, hook the service, or kill it. | None. Use a long password: PBKDF2 (150 000 iterations) slows guessing but a 4-digit PIN falls in seconds offline. |
| 7 | Change the phone clock | Throttling after 5 wrong guesses uses wall-clock time, so moving the clock forward ends a lock-out early. | Mitigated only partly (a lock-out is capped to 15 min and a wrong guess always costs a full PBKDF2). Needs access to Settings, see #1. |
| 8 | Content shown **outside** the locked app's window | See section B. | |

## B. Things AppLock cannot hide (they are not "the app being opened")

* **Notifications** (text, heads-up banners, inline-reply, lock-screen previews). Hide sensitive notification content in system settings.
* **Recents thumbnails**: the OS stores a snapshot of the locked app when you leave it. AppLock cannot make another app's snapshot blank (only that app can, with `FLAG_SECURE`). AppLock's own screens do set `FLAG_SECURE`.
* **Picture-in-picture, floating/freeform windows, widgets, bubbles, always-on screen mirroring / casting**: content already on screen in a separate window is not "opened", so no event fires.
* **Background activity**: a locked messaging app keeps receiving data, playing audio, or holding a call. AppLock only guards the user interface.
* **Assistant / "Share" / "Open with" sheets** and other system dialogs: windows of `com.android.systemui` and `android` are deliberately ignored (otherwise the notification shade and keyboards would relock the app you are using). Consequently those two packages cannot be locked.

## C. Detection-related limitations

1. **Not zero-latency.** The system reports a window *after* it has started to appear. AppLock then adds an opaque overlay (expected to be fast, but latency was not measured) and starts the password screen. A brief flash of the app is possible, and an app that draws extremely quickly can be visible for a moment. The latency was **not measured on a device**.
2. **Already-foreground app when the service starts.** If you enable the service (or it is restarted after a crash / OEM kill) while a locked app is on screen, no event fires until the foreground window changes; that app is not locked until you leave it and come back.
3. **Package-name based.** Cloned/dual apps (Samsung "Dual Messenger", Xiaomi "Second space", work profile, Private Space) are different users or packages. Only apps visible to this install, with the package name you toggled, are locked.
4. **Apps without a launcher icon** are not shown in the list (so internal system apps are not lockable from the UI).
5. **Dialogs hosted by another package** (e.g. a permission dialog from the system permission controller) are a "different app" and end the unlocked session, so the app underneath asks for the password again afterwards. This is a deliberate fail-safe; it can be annoying.
6. **Recents detection is heuristic.** A window whose class name contains "Recents" ends the unlocked session. On launchers where Recents is part of the launcher window, a launcher window event also ends it. On devices where Recents lives in SystemUI under a different class name, the session continues until another app comes to the front or the screen turns off.
7. **Split-screen / multi-window.** AppLock keeps exactly one unlocked app. Events are delivered for the window that gains focus, so: both panes can be visible at once; the pane that does not have focus is not re-checked; unlocking a second locked app locks the first one again when focus returns to it. The behaviour of the full-screen password screen while in split-screen is **untested** and may differ per device.
8. **Rapid switching** is handled by the state machine (the latest locked app always gets the challenge; unit-tested), but real-device timing under heavy load is untested.
9. **Screen off.** An unlocked app is locked again when the screen turns off: the password screen is placed in front of it while the screen is off, so it is there at wake-up. If the OS kills AppLock's process between screen off and wake-up, that protection is lost.

## D. Platform / device limitations

* **Accessibility service required.** It cannot work without it. Some banking and other apps refuse to run, or show a warning, while an accessibility service is enabled.
* **Android 13+ "restricted settings"**: for a sideloaded APK the accessibility switch is greyed out until you allow restricted settings (see README).
* **OEM battery managers** (Xiaomi, Huawei, Oppo/Realme, Samsung "sleeping apps") may stop the service. Set AppLock's battery usage to *Unrestricted* and enable auto-start where the OEM has such a setting.
* **Starting an activity from an accessibility service while another app is in front** is, as far as is known, allowed by Android, but this was **not verified on a device or on every Android release**. If a vendor blocks it, the opaque overlay stays up (fail closed) instead of the password screen; press Home to leave it.
* **Password recovery does not exist.** There is no server and no recovery e-mail. If you forget the password, the only way back is clearing AppLock's data (which removes all locks).
* Passwords are held in `char[]` and wiped after use, but the Android text-field and keyboard stacks make copies the app cannot control.
* The stored hash is not additionally encrypted with a hardware-backed (Keystore) key. On a non-rooted device the file is private to the app and backups are disabled (`allowBackup=false`).

## E. What was and was not verified (honest status)

| Item | Status |
|------|--------|
| All Kotlin sources compile against `android.jar` (API 35) | Verified in the authoring environment |
| 35 unit tests (hashing, throttling, lock state machine) pass | Verified in the authoring environment, run against a minimal JUnit stub (real JUnit runs in CI) |
| Resource XML well-formedness | Verified (xmllint) |
| Full Gradle build, resource linking (aapt2), R8, signing, APK | **Not run here** (network access to Google/Maven was blocked). Built by the included GitHub Actions workflow |
| Behaviour on a real device / emulator (service, overlay, split-screen, notifications, OEM variance) | **Not tested**. Use the manual checklist in README |
