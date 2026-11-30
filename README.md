# AppLock

A minimal, native Android app lock written in Kotlin. Pick apps in a list; when one of them comes to
the foreground a full-screen password screen appears, and the app is only usable after the correct
password. Leave the app (Home, Recents, another app, screen off) and it is locked again.

* No `INTERNET` permission, no analytics, no ads, no accounts, no server. **No permissions at all** in the manifest.
* Zero runtime dependencies (plain Android framework APIs, no AppCompat/Material): small APK.
* `minSdk 26` (Android 8.0), `targetSdk 34`, `compileSdk 35`.

> **Status:** the code compiles and the 35 unit tests pass, but the APK itself could not be built in the
> environment where this project was written (Google/Maven downloads were blocked). A GitHub Actions
> workflow is included that builds, verifies and publishes the APK. Nothing has been run on a device yet.
> See [docs/LIMITATIONS.md](docs/LIMITATIONS.md), section E.

## 1. Get the APK

### Option A: GitHub Actions (no local setup)
1. Create a GitHub repository and push this folder (`git init && git add . && git commit -m init && git push`).
2. Open the **Actions** tab, then **Build AppLock APK**, then **Run workflow** (it also runs on every push).
3. When it finishes, download the artifact **AppLock-release-apk** (contains `app-release.apk`).
   The job runs the unit tests, verifies the signature and fails if the APK requests `INTERNET`.

### Option B: Android Studio
1. Install Android Studio (Ladybug or newer) and let it install SDK Platform 35.
2. *File > Open* this folder, wait for Gradle sync.
3. *Build > Generate App Bundles or APKs > Generate APKs*, with build variant **release**.
   Output: `app/build/outputs/apk/release/app-release.apk`.

### Option C: command line
Needs JDK 17 and the Android SDK (`ANDROID_HOME`, platform 35, build-tools 35.0.0).
```
./gradlew testDebugUnitTest      # unit tests
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
```

**Signing.** By default the release APK is signed with the auto-generated debug key, which is fine for
installing on your own phone. That key differs between machines/CI runs, so installing a build from
another machine over an existing one fails (uninstall first, which also deletes AppLock's settings).
For stable updates create your own key and export, before building:
`APPLOCK_KEYSTORE=/path/key.jks APPLOCK_KEYSTORE_PASSWORD=… APPLOCK_KEY_ALIAS=… APPLOCK_KEY_PASSWORD=…`
(Create one with `keytool -genkeypair -v -keystore key.jks -alias applock -keyalg RSA -keysize 4096 -validity 10000`.)
The release build is **non-debuggable**, so `adb run-as` cannot read the stored password hash.

## 2. Install

* With a cable: enable USB debugging, then `adb install -r app-release.apk`. Switch USB debugging off again afterwards.
* Without a cable: copy the APK to the phone, open it, allow "Install unknown apps" for the file manager/browser you used.

## 3. Required permission setup

There are no runtime permissions. AppLock needs **one system setting**, which only you can turn on:

1. Open AppLock. On first start choose a password (minimum 4 characters; a longer password is much safer).
2. The yellow banner says *Protection is OFF*. Tap **Open accessibility settings**.
3. Find **AppLock** (under *Installed apps* / *Downloaded apps*), switch it **On**, confirm the dialog.
   The service can only see *which app/window came to the front*; it is configured without the right to read screen content.
4. **Android 13+ and the switch is greyed out / "Restricted setting"** (typical for sideloaded APKs):
   *Settings > Apps > AppLock > ⋮ (top right) > Allow restricted settings*, then repeat step 3.
   (If the ⋮ menu is missing, first tap the greyed-out switch once so Android offers it.)
5. Back in AppLock the banner turns green: *Protection is ON*.
6. **Recommended hardening:**
   * Lock the system **Settings** app in the list. Otherwise anyone holding your unlocked phone can switch the service off.
   * Set AppLock's battery usage to **Unrestricted** (and allow auto-start on Xiaomi/Huawei/Oppo/Samsung), or the OS may stop the service.
   * Keep a normal screen lock and turn USB debugging off.
   * Hide sensitive content in notifications (AppLock cannot).

AppLock's own settings screen needs the password every time you open it or return to it.
After a reboot Android re-enables the accessibility service by itself; the password and the list of
locked apps are stored persistently (private storage, survive restarts).

## 4. How it works

```
AccessibilityService (events: window state changed only, no content access)
   └─ onAccessibilityEvent(pkg, className)          O(1): hash-set lookup in memory, no disk, no polling
        └─ LockPolicy.onForeground(...)  ─── pure Kotlin state machine (unit tested)
             ├─ LOCK    → instant opaque overlay (TYPE_ACCESSIBILITY_OVERLAY) + start LockActivity
             │            watchdog re-launches the activity if it did not appear (overlay stays: fail closed)
             ├─ RELEASE → user went elsewhere: remove overlay
             └─ NONE
LockActivity  FLAG_SECURE, password field, Back = go Home, never reveals the app without the password
MainActivity  password gate on every (re)entry; app list with a switch per app; change password
Store         SharedPreferences: PBKDF2 hash, locked package set (also cached in memory), throttle counters
```

* **Password storage:** PBKDF2-HMAC-SHA256, random 16-byte salt per password, 150 000 iterations, stored as
  `pbkdf2-sha256:<iterations>:<salt>:<hash>`; constant-time comparison; the password itself is never stored; `char[]` wiped after use.
* **Brute-force throttling:** 5 free wrong guesses, then 30 s, doubling per further miss, capped at 15 min; persisted across restarts.
* **Leaving an app locks it again:** an unlocked session belongs to exactly one app and ends when any other
  app/launcher/Recents window comes to the front, or the screen turns off. Notification shade and keyboards are ignored so they don't relock the app you are using.
* **Battery:** no foreground service, no wake locks, no timers while idle. Work happens only when Android delivers a window-change event. A 700 ms watchdog runs only while a lock screen is being brought up.
* **Rapid switching / split-screen / notifications:** each foreground event is evaluated independently, the newest locked app always gets the challenge, a duplicate event for the same app does not relaunch the screen, tapping a notification that opens a locked app is just another foreground event. Details and gaps: [docs/LIMITATIONS.md](docs/LIMITATIONS.md).

## 5. Tests

Unit tests (JVM, `app/src/test`): `PasswordHasherTest` (round trip, salt uniqueness, malformed input, unicode, tampering),
`AttemptLimiterTest` (throttle schedule, cap, persistence, clock rollback), `LockPolicyTest`
(20 scenarios: unlock, leave and re-lock, notification shade, keyboard, rapid switching, duplicates, cancel, recents, screen off, ...).

```
./gradlew testDebugUnitTest      # report: app/build/reports/tests/testDebugUnitTest/index.html
```

### Manual checklist on a real device (not automated)
1. Lock app X. Open X: password screen appears at once; no content visible; wrong password rejected; correct password opens X.
2. Press Home, open X again: password asked again. Same after Recents and after screen off/on.
3. Pull down the notification shade while X is unlocked: X stays unlocked. Tap a notification of locked app Y: password asked.
4. Switch X to Y to X quickly several times: always asked for the app in front, never a crash or a stuck black screen.
5. Split-screen with a locked app in one pane (see limitations, section C.7).
6. Press Back on the password screen: lands on the home screen, X not revealed.
7. Open AppLock: password asked; leave and return: asked again.
8. Reboot: protection on without re-configuring; locked list intact.
9. Five wrong passwords: input blocked with a countdown.
10. Disable the accessibility service: the banner in AppLock shows *Protection is OFF*.

## 6. Layout

```
app/src/main/java/com/minimal/applock/
  core/PasswordHasher.kt  core/AttemptLimiter.kt  core/LockPolicy.kt   (pure Kotlin, unit-tested)
  AppLockService.kt  LockActivity.kt  MainActivity.kt  Store.kt  Ui.kt  AppRepository.kt  AppLockApp.kt
app/src/test/…            unit tests
.github/workflows/build.yml   CI: tests, release APK, signature/permission verification
docs/LIMITATIONS.md       known limitations and possible bypasses
```
