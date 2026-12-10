<div align="center">

<img src="docs/icon.png" alt="PlusKey Utility Icon" width="88" height="88" />

# PlusKey Utility

**A lightweight, zero-wakelock Plus Key remapper for OnePlus devices.**  
Map **Short press**, **Double press**, and **Press & hold** to apps, links, intents, media controls, flashlight, DND, lock screen, or screenshot — without draining your battery or breaking banking apps.

<p align="center">
  <a href="https://github.com/Ragib-Rownak/PlusKey-Utility/releases/latest">
    <img src="https://img.shields.io/badge/Download-Latest%20APK-006D5B?style=for-the-badge&logo=android&logoColor=white" alt="Download Latest APK" height="32" />
  </a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-15%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 15+" height="20" />
  <img src="https://img.shields.io/badge/APK-~2.7%20MB-006D5B?style=flat-square" alt="APK Size ~2.7 MB" height="20" />
  <img src="https://img.shields.io/badge/Wakelocks-Zero-brightgreen?style=flat-square" alt="Zero Wakelocks" height="20" />
  <img src="https://img.shields.io/badge/Internet%20Permission-None-blue?style=flat-square" alt="No Internet Permission" height="20" />
</p>

</div>

---

## Key Features

* **Zero wakelocks, zero battery overhead** — `WAKE_LOCK` is stripped from the release manifest. Listeners block passively on I/O and never keep the CPU awake, so standby battery life is unaffected. Works with the screen on (plus optional lock-screen triggers for Flashlight and Media).
* **Banking-app friendly (Logcat backend)** — Many banking and work apps refuse to open while USB or Wireless debugging is enabled. Backend B solves this: grant `READ_LOGS` once over ADB, then turn debugging completely off.
* **Ultra-lightweight & private** — ~2.7 MB R8-minified APK with zero `INTERNET` permission, no analytics, and `allowBackup="false"`. Key events and log lines are never written to disk.
* **Two independent backends** *(strictly one active at a time — never auto-fallback)*:
  * **Backend A — Shizuku (`Nightzuku` recommended):** Reads `/dev/input/event*` directly through a shell `UserService`. Survives app swipe-away and supports every action, including Lock screen and Screenshot. **Nightzuku** is strongly recommended over standard Shizuku because its built-in watchdog automatically recovers the Shizuku daemon if the system interrupts it. *(Requires Wireless or USB debugging enabled.)*
  * **Backend B — Logcat:** Reads system key events via a quiet `specialUse` foreground service. Lets you keep USB and Wireless debugging turned **off** after a one-time ADB grant. *(Android 13–16 requires a one-time foreground consent tap after each reboot or service restart.)*

---

## Device Compatibility

* **Designed for:** OnePlus devices equipped with a **Plus Key** running **Android 15+** (ColorOS 15/16 or OxygenOS 15/16).
* **Verified on:** **OnePlus Ace 6T** (ColorOS 16 / Android 16).
* **Other OnePlus Plus Key models:** Expected to be compatible as long as the device exposes the Plus Key on `gpio-keys` with scan code `735` (`0x02DF`) for Backend A, and uses the OPLUS `KEYLOG_PhoneWindowManagerExtImpl` log format for Backend B. Other models have not yet been hardware-tested — feedback and issue reports are welcome.

---

## Prerequisite (Both Backends)

1. Open **System Settings → Plus Key** (or Action Button settings) and set **every** stock Plus Key gesture to **None**.
2. Disable any other key remapper targeting the Plus Key. Otherwise Mind Space or another stock action will fire alongside PlusKey Utility.

---

## Setup

### Backend A: Shizuku (Nightzuku Recommended)

> **Why Nightzuku?** Standard Shizuku works, but **Nightzuku** (`kerneldroid.nightzuku`) is recommended because it includes a watchdog that automatically restores the Shizuku daemon if ColorOS/OxygenOS interrupts it.

1. Enable **Developer options** → turn **Wireless debugging ON** (or USB debugging) and turn **Disable permission monitoring** on (ColorOS).
2. Open **Nightzuku**, ensure the **legacy Shizuku wire** is enabled, and start the service.
3. Open **PlusKey Utility → Backend → Shizuku → Set up**:
   * Check *"I set the stock Plus Key action to None"*.
   * Tap **Grant permission** and choose **Allow all the time** (including UserService access).
4. Press the **Plus Key** once — the Home status chip changes from amber **Unconfirmed** to green **Ready**.

### Backend B: Logcat (No Debugging Required After Setup)

> **Best for banking apps:** Once the one-time ADB grant below is complete, you can turn **Wireless debugging, USB debugging, and Developer options off**.

1. In **System Settings → Apps → PlusKey Utility**, enable:
   * **Allow background activity** (unrestricted battery), and
   * **Auto-launch** (and optionally lock the app in recents on ColorOS).
2. Run the one-time ADB grant from a computer:
   ```bash
   adb shell pm grant dev.spearhead.pluskey android.permission.READ_LOGS
   adb shell am force-stop dev.spearhead.pluskey
   ```
   *(The `READ_LOGS` grant survives same-key updates and reboots; uninstalling removes it. You can disable debugging now.)*
3. Reopen **PlusKey Utility → Backend → Logcat → Set up**:
   * Complete the checkboxes, confirm Step 1 (`READ_LOGS`) is **Done**, and allow **Notifications** in Step 2.
   * Keep the app open on screen, tap **Start listener**, and tap **Allow** on Android's one-time log-access prompt.
4. Press the **Plus Key** once — status changes from **Unconfirmed** to green **Ready**.

---

## Supported Actions & Lock-Screen Rules

| Action | Backend A (Shizuku) | Backend B (Logcat) | Allowed while locked? |
|---|:---:|:---:|:---:|
| Open app (`LaunchApp`) | Yes | Yes *(needs Display over other apps)* | No |
| Open link / `intent:` URI (`OpenUri`) | Yes | Yes *(needs Display over other apps)* | No |
| Media Play/Pause, Next, Previous | Yes | Yes | Optional |
| Flashlight (`ToggleTorch`) | Yes | Yes | Optional |
| Do Not Disturb (`ToggleDnd`) | Yes | Yes *(needs DND access; Android 15+ app rule only)* | No |
| Lock screen (`LockScreen`) | Yes | Inactive *(kept if mapped)* | No |
| Screenshot (`Screenshot`) | Yes | Inactive *(kept if mapped)* | No |

*Screen-off and AOD presses are always ignored to preserve zero-wakelock standby battery life and prevent pocket presses.*

---

## Building & Signing the Release (R8) APK

Keep **one** personal release keystore outside Git (never commit `*.jks`, `*.keystore`, or `keystore.properties` — all are in `.gitignore`).

1. Generate your keystore once (example path outside the repo):
   ```bash
   keytool -genkeypair -v \
     -keystore ~/pluskey-release.jks \
     -alias pluskey \
     -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Create `keystore.properties` in the project root:
   ```properties
   storeFile=/home/<you>/pluskey-release.jks
   storePassword=<your-store-password>
   keyAlias=pluskey
   keyPassword=<your-key-password>
   ```
3. Build tests, lint, and the R8 release APK:
   ```bash
   ./gradlew testDebugUnitTest lintDebug lintRelease assembleRelease
   ```
   Output APK: `app/build/outputs/apk/release/app-release.apk`.

> **Switching from debug to release signature:** Uninstall the debug build first (`adb uninstall dev.spearhead.pluskey`), install `app-release.apk`, and grant Nightzuku / `READ_LOGS` once for the release signature. Future updates signed with the same release key keep all grants.

---

## Revert (Full Clean Removal)

1. Open **PlusKey Utility**, turn **Remapping OFF**, and confirm status is **Disabled** (not `StopUnconfirmed`).
2. Revoke PlusKey Utility in **Nightzuku / Shizuku**.
3. Revoke `READ_LOGS` *(optional — uninstalling also removes it)*:
   ```bash
   adb shell pm revoke dev.spearhead.pluskey android.permission.READ_LOGS
   ```
4. Uninstall the app (`adb uninstall dev.spearhead.pluskey`).
5. Restore your stock Plus Key actions and Developer options settings if desired.

---

## Troubleshooting

* **Mind Space (or another stock action) fires at the same time:** Check System Settings and make sure *all* stock Plus Key gestures are set to **None**.
* **Status shows `StopUnconfirmed` and Logcat is disabled:** Nightzuku was stopped or permission was revoked before the Shizuku daemon could confirm exit. Start Nightzuku (or re-allow PlusKey Utility) and tap **Check again**, or reboot your phone.
* **Logcat stays `Unconfirmed` and Retry has a 60 s countdown:** Android caches log-access consent/denial decisions for **60 seconds**. Wait for the countdown to finish, keep PlusKey Utility open on screen, tap **Retry log access**, and tap **Allow**.
* **Logcat stops after reboot or background kill:** Android 13–16 requires a fresh foreground consent tap for every new `logcat` session. Tap the *"PlusKey Utility stopped — Tap to resume"* notification, then tap **Start listener → Allow**. Make sure ColorOS unrestricted battery and auto-launch are enabled.
* **Open app / Open link fails on Logcat:** Grant **Display over other apps** for PlusKey Utility (tap **Allow overlay** in the Test banner).
* **Do Not Disturb fails on Logcat:** Grant **Do Not Disturb access** (tap **Open DND access** in the Test banner). Note that Android 15+ limits app-level DND toggles to the app's own rule.
* **Row shows `(app not installed)`:** The mapped target app was uninstalled; tap the gesture row to choose a different action or app.
