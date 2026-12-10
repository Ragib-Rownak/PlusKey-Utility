# AGENTS.md: PlusKey Utility (OnePlus Ace 6T Plus Key remapper)

Spec v2.0, 2026-12-06. Owner: Spearhead. Read this whole file before any task.
**MUST / MUST NOT** are hard rules. **UNVERIFIED** means not yet proven on the phone; never treat it as fact.

## 1. Rules for the AI agent
1. **No code until Spearhead says "start Mx"** for a named milestone (section 11). Planning and questions are fine.
2. One milestone at a time: short plan, wait for approval, implement, give test steps, stop.
3. MUST NOT invent APIs, flags or behaviour. Check official docs or library source, or mark UNVERIFIED.
4. MUST NOT suggest third-party apps. MUST NOT add a dependency outside section 4 without asking.
5. Ask before any command that changes the phone (install, uninstall, `pm grant`, `settings put`, reboot).
6. Never claim something works unless it was run. Spearhead tests on the phone and reports back.
7. Spearhead is learning Jetpack Compose: explain new concepts briefly, keep diffs small, let him write simple UI parts if he wants.
8. Record spike results in section 13. If this file is unclear or contradicts the phone, stop and ask.

## 2. Goal and scope
A small personal app that maps the Plus Key to actions for **three gestures: short press, double press, press and hold (long)**. Two selectable backends: **A = Shizuku (via Nightzuku)** and **B = Logcat**. No app-held wakelock. Works with the screen on only.

Out of scope: waking the phone, screen-off actions, accessibility service, root, free-form shell commands, other keys, Play Store, cloud, analytics, backup.

| Item | Value |
|---|---|
| Phone | OnePlus Ace 6T, ColorOS 16 China ROM (Android 16 assumed; confirm in S0) |
| Key | scan code **735 = 0x02DF**, device `gpio-keys` (seen via a Shizuku-level key capture) |
| Privilege tool | Nightzuku (`kerneldroid.nightzuku`), a Shizuku fork |

Every stock Plus Key setting on the phone (one per gesture, if ColorOS has separate ones) MUST be set to "None", and any other key remapper must not handle this key. Otherwise Mind Space or another action fires too.

## 3. Hard rules
- **No wakelock.** MUST NOT use `WAKE_LOCK`, `newWakeLock`, `FLAG_KEEP_SCREEN_ON`/`keepScreenOn`, `WifiLock`, `AlarmManager`, `WorkManager`, `JobScheduler`, silent audio, polling or `delay()` loops, injected wake key events, `turnScreenOn`, or a battery-optimisation exemption request. The only foreground service allowed is Backend B's (8.4). Listeners block on I/O (`Os.poll` with infinite timeout counts as blocking). Timers exist only while handling a gesture, action or bounded retry, and use uptime-based `Handler` timers. Release manifest MUST NOT contain `WAKE_LOCK`.
- **Privacy.** No `INTERNET` permission (add `tools:node="remove"` guards for `INTERNET` and `WAKE_LOCK`). `allowBackup="false"`. No analytics. Key events and log lines are never written to disk; Diagnostics keep at most 50 parsed events in memory.
- **Safe actions.** Actions are a closed typed set (section 9). No free-form command string crosses any interface. Start processes with argument lists, never `sh -c`.
- **One backend at a time.** Switching = stop old, **confirm it is stopped**, then start new. Never auto-fallback. Master "disable" stops the active backend fully. Two active backends would double every action.

## 4. Tech stack
Kotlin, Jetpack Compose, Material 3, single Activity. App display name "PlusKey Utility" (`app_name` string, launcher label and top bar); App ID `dev.spearhead.pluskey` (change only before M1). `minSdk 35`, `targetSdk 36`, latest stable Gradle/AGP/Compose BOM (no alpha). Allowed libraries: AndroidX core/activity-compose/lifecycle/navigation/datastore-preferences, kotlinx-coroutines, `dev.rikka.shizuku:api` and `:provider` (changelog shows 13.1.5; check Maven Central), JUnit. Use built-in `org.json`. `buildFeatures { aidl = true; buildConfig = true; compose = true }`.

## 5. Architecture
```
UI (Compose) -> ViewModel -> BackendController
   |-- ShizukuBackend --AIDL--> ListenerUserService (shell process): InputReader -> GestureEngine -> ShellActionExecutor
   |-- LogcatBackend  -------> LogcatListenerService (foreground): LogcatReader -> GestureEngine -> AppActionExecutor
```
Packages: `core/` (models, `GestureEngine`, pure Kotlin), `backend/shizuku`, `backend/logcat`, `actions/`, `data/` (DataStore), `ui/`. Both backends use the same `GestureEngine`, which takes a clock (uptime and elapsedRealtime) and a scheduler so it can be unit tested.

Settings: `activeBackend` NONE/SHIZUKU/LOGCAT, `enabled`, mapping per gesture (SINGLE, DOUBLE, LONG → action, `allowWhenLocked`), `longPressMs` 500 [300..1500], `doubleWindowMs` 300 [200..600], `configRevision`. Defaults: everything None, backend NONE, disabled. Corrupt values load as None.

Status shown in UI: Disabled, NeedsSetup, Starting, **Unconfirmed** (reader running, no key event seen yet), **Listening** (only after a real press), Stopped, StopUnconfirmed, Error. The UI MUST NOT show green before Listening.

## 6. Gesture engine (shared)
**Meaning.** SINGLE = one press. DOUBLE = two presses within `doubleWindowMs`. LONG = held for at least `longPressMs`. A gesture that is not mapped (None, unsupported by the backend, or blocked by screen/lock rules) never delays another one: with DOUBLE unmapped, SINGLE fires at once; with LONG unmapped, a long hold is just a normal press.

**Engine rules**
- One thread. Readers and timers post to it. **Every transition cancels all timers and bumps a generation number**; a timer fires only if its generation still matches. Long timer is armed on Down only. Double window is armed on Up of the first press only. A 10 s hold guard (armed on Down, cancelled on Up) resets to IDLE.
- Reset to IDLE on config change, backend stop, reader error, or a stale event.
- Actions run on one worker, 5 s timeout, at most one queued (extras dropped). Stop, switch and config change drop queued actions.
- **Sleep safety.** Uptime freezes in sleep. Store `elapsedRealtime` at every pending state, timer and queued action. If an event or timer arrives later than the window plus 1 s (by elapsedRealtime), reset to IDLE **before** handling it. Queued actions older than 2 s are dropped.
- **Screen/lock** (section 10): checked at the first Down and again right before executing; the stricter result wins. A press dropped at Down also drops its Up.

**Down/Up mode (Backend A)**
| State | Event | Result |
|---|---|---|
| IDLE | Down | PRESSED1; arm long timer if LONG mapped |
| PRESSED1 | long timer | fire LONG; LONG_DONE |
| PRESSED1 | Up, DOUBLE mapped | WAIT_SECOND; arm window |
| PRESSED1 | Up, DOUBLE unmapped | fire SINGLE; IDLE |
| WAIT_SECOND | window expires | fire SINGLE; IDLE |
| WAIT_SECOND | Down | PRESSED2; arm long timer if LONG mapped |
| WAIT_SECOND | Up | ignore |
| PRESSED2 | Up | fire DOUBLE; IDLE |
| PRESSED2 | long timer | fire LONG only (first tap discarded); LONG_DONE |
| LONG_DONE | Up | IDLE |
| LONG_DONE | Down | ignore |
| IDLE | Up | ignore |
| PRESSED1/2, LONG_DONE | Down again | ignore |
| PRESSED1/2, LONG_DONE | 10 s guard | IDLE |

**PressComplete mode (Backend B default).** The log gives a finished press `(downTime, upTime)`, so LONG fires **on release** (UI says so).
- `hold = upTime - downTime`. Long if LONG mapped and `hold >= longPressMs`; else a tap. Ignore reports with `hold >= 10 s`.
- A tap "joins" a waiting tap if `new.downTime - waiting.upTime <= doubleWindowMs`.
- Tap: joins → DOUBLE. Else if DOUBLE mapped → wait. Else SINGLE. A report that does not join a waiting tap first fires SINGLE for the waiting one. A long press discards a joining waiting tap.
- Waiting-tap expiry (from receipt): `doubleWindowMs + (LONG mapped ? longPressMs : 10 s) + 100 ms`, then fire SINGLE. Remember its `upTime`; a later tap starting within `doubleWindowMs` of it does nothing.
- Known limits shown in UI: SINGLE is slower when DOUBLE is mapped.

**Required unit tests:** single (DOUBLE mapped and not); double; two slow taps = two singles; long at threshold −1 ms and at threshold; LONG unmapped; tap-then-hold; triple tap = double + single; slightly slow double tap with LONG mapped must give DOUBLE (no stale long timer); third Down just after a DOUBLE; Up without Down; duplicate Down; missing Up; screen off at Down (its Up discarded); locked at Down but unlocked at execute; reset mid-gesture; timer firing late after sleep; first event after sleep inside the old window; stale queued action; every PressComplete rule; duplicate log event; disable with an action queued.

## 7. Backend A: Shizuku (Nightzuku)
**Requirements**
- Nightzuku installed and running, its legacy Shizuku wire enabled, and our app granted access including the **UserService** capability.
- Developer options and **USB debugging stay ON** (Shizuku guide: turning them off causes random stops). On ColorOS also turn off "Permission monitoring" in Developer options (label varies). This conflicts with Spearhead's earlier wish to turn debugging off; **he must accept that before M4**, otherwise only Backend B fits it.
- Whether wireless debugging can be off afterwards, and whether Nightzuku restarts after reboot, are UNVERIFIED (S7, S8).
- Detect Shizuku by API (`pingBinder`), not by package name.

**Manifest** (library also merges `API_V23` permission and `V3_SUPPORT` meta-data; do not remove them):
```xml
<provider android:name="rikka.shizuku.ShizukuProvider"
    android:authorities="${applicationId}.shizuku" android:multiprocess="false"
    android:enabled="true" android:exported="true"
    android:permission="android.permission.INTERACT_ACROSS_USERS_FULL" />
```
If the binder never arrives although Nightzuku runs: report to Spearhead (Nightzuku has a compatibility option for apps that look for the official Shizuku ID). Change nothing yourself.

**Connection.** Register binder-received (sticky) and binder-dead listeners in `Application`; call no other Shizuku method before the binder is alive. `pingBinder()` false → NeedsSetup. `isPreV11()` → unsupported. Request permission only from a user tap; the Shizuku permission dialog opens by itself when the user taps "Grant permission" (the user does not have to enter Shizuku first or flip a switch); if "deny and don't ask again" (`shouldShowRequestPermissionRationale`), no dialog appears any more, so explain how to re-allow in Nightzuku's allowed-apps list. Whether Nightzuku shows the dialog and lists the app is UNVERIFIED (S3). `getUid()` should be 2000 (shell) or 0; anything else is Error.

**UserService** `ListenerUserService : IListenerService.Stub` (no-arg and `Context` constructors, `@Keep`, R8 keep rules). It is not a normal app process: no `registerReceiver`, no app DataStore or files.
- `UserServiceArgs`: `tag("pluskey-listener")`, `daemon(true)`, `processNameSuffix("listener")`, `debuggable(BuildConfig.DEBUG)`, `version(SERVICE_VERSION)`. `SERVICE_VERSION` MUST change with every service or AIDL change (otherwise the old daemon keeps running).
- AIDL, every method with an explicit id: `destroy()=16777114`, `protocolVersion()=1`, `applyConfig(String json)=2`, `start()=3`, `stopListening()=4`, `getStatus()=5`, `setEventListener(l)=6` (diagnostics, oneway), `testAction(String json)=7` (UI Test button; same rules as a real press).
- Every method checks `Binder.getCallingUid()` = our app only. On each press the daemon checks that our package is installed and its UID still equals the one recorded at start; otherwise it runs `destroy()`. Daemon also exits with an Error if a second listener instance exists (UNVERIFIED how; decide in S4/S6).
- `destroy()` stops timers, closes input, kills children, `System.exit(0)`. Unbinding alone does not kill the process.
- Config lives in daemon memory only. The app pushes it on every connect and change, replaced atomically with `configRevision`; invalid config clears all mappings; UI shows "not applied" until the revision matches. No config means no actions.

**Reading the key**
- At each start run one-shot `getevent -p` and pick the device named `gpio-keys` whose KEY list contains `02df`. Never hardcode `/dev/input/eventN`. Zero or several matches → Error.
- Preferred (UNVERIFIED, S4): read the node with `android.system.Os`, waiting in `Os.poll` (infinite timeout) on the node plus a self-pipe so `stopListening()` can end the thread at once. `input_event` is 24 bytes (64-bit) or 16 (32-bit), native byte order. `POLLERR/HUP/NVAL` and EOF are errors; retry `EINTR`.
- Accept only `type=0x0001`, `code=0x02df`; value 1 = down, 0 = up, 2 = repeat (ignore). `SYN_DROPPED` resets the engine.
- **Stale rule:** direct reads carry a wall-clock timestamp; if it differs from `System.currentTimeMillis()` by more than 2 s, discard and reset. Gesture timing uses uptime at receipt.
- Fallback `getevent -q` child process is allowed only with Spearhead's approval and a passing sleep test (its timestamps are monotonic and cannot enforce the stale rule).
- MUST NOT grab the device (`EVIOCGRAB`) or inject events.
- On read error: reset, rediscover at most 3 times (1 s, 2 s, 4 s), then Error. `stopListening()` returns only after the reader thread ended; `start()` with a live reader does nothing.

**Screen/lock in the daemon:** read power "interactive" and keyguard "locked" at event time (UNVERIFIED, S5). If either cannot be read, do not execute and show Error.

**Lifecycle and stopping**
- Daemon mode should outlive the app UI (UNVERIFIED on ColorOS, S6). If Nightzuku stops or the phone reboots the daemon is gone; when the app next gets the binder and settings say Shizuku + enabled, it binds, pushes config and starts.
- **Proving the daemon is gone:** before the first bind persist `daemonMayBeAlive=true` with `Settings.Global.BOOT_COUNT`. To stop: get the service binder (held or via `peekUserService`), `stopListening()`, `unbindUserService(..., remove=true)`, wait up to 5 s for binder death. Clear the flag only when that succeeds or the boot count changed. While the flag is set after a stop request: status StopUnconfirmed, never "Disabled", **never start Backend B**; tell the user to restore Nightzuku access or reboot.
- On every app foreground and every binder arrival, call `peekUserService` and stop any running service that is not both active and enabled, whatever the flag says.

## 8. Backend B: Logcat
**One-time grant (ADB, then debugging may be turned off):**
```
adb shell pm grant dev.spearhead.pluskey android.permission.READ_LOGS
adb shell am force-stop dev.spearhead.pluskey
```
The grant should survive reboot and same-key updates (S9); uninstalling removes it. ColorOS may need the "Permission monitoring" switch off for the grant.

**8.2 Log-access consent (AOSP behaviour; ColorOS may differ).** On Android 13+ each new log reader needs consent.
- The dialog shows **only if the app is the top app**; otherwise the request is declined.
- Approve and decline are each cached for **60 s**; an unanswered dialog is declined after about 400 s.
- A declined reader keeps running but sees only the app's own lines (looks alive, is deaf). An approved reader keeps working after the app leaves the screen.
- Therefore start the reader **only** from a resumed, focused Activity after a user tap, spawning the log process immediately. Never from boot, a receiver, a background service or a retry timer.
- Status stays `Unconfirmed` ("Press the Plus Key once") until a valid event arrives. **Retry** = destroy the log process, wait for exit, start a new one from the foreground Activity; the button is disabled with a countdown until 60 s after the previous start. Explanations to show: access denied, dialog ignored, app not on top, key line not found.
- Keep the log process alive across screen off/on; restarting needs consent again.

**8.3 Reader**
- Line format is UNVERIFIED (S2). Expect something like `KeyEvent { action=..., keyCode=KEYCODE_ACTION_BUTTON_CLICK, scanCode=735 ... eventTime=..., downTime=... }`. The profile (tag, buffer, uid form, whether Down/Up lines exist) is a compile-time constant filled from S2, never user-editable. **Backend B stays unavailable until S2 fills it in.**
- Command shape (verify on device): `logcat -b <buffer> -v epoch -v uid -T 1 <TAG>:V *:S`, as an argument list.
- Accept a line only if the whole structure matches: expected tag, system writer uid, `scanCode=735` as a whole number, parsable action/`downTime`/`eventTime`.
- Discard events older than the reader start, and older than 3 s at receipt (checked against both `eventTime`/uptime and the line's epoch time vs `System.currentTimeMillis()`).
- De-duplicate on `(action, downTime)`, last 20. Ignore `repeatCount > 0`. A cancelled or stale line never fires; if a press is open, reset.
- Use PressComplete mode. Down/Up mode only if S2 shows both lines reliable with under 100 ms delay and Spearhead approves. If only a Down line exists, stop and ask.
- Parser is a pure function, unit-tested with real captured lines (personal data removed). Never log matched lines. If the format changes, show "key line not recognised"; never loosen filters automatically.

**8.4 Foreground service:** type `specialUse` with `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, `START_NOT_STICKY`, quiet ongoing notification with a Stop button. If the log process dies: status Stopped, notification "Tap to resume" (the user restarts it from the Activity). `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` only post "Tap to resume". Without notification permission, refuse to start. On every app open show the real state, not the saved one. ColorOS settings the user applies: unrestricted battery use, auto-launch, lock in recents (effect UNVERIFIED).

## 9. Actions
| Action | Shizuku executor (shell) | Logcat executor (app) |
|---|---|---|
| LaunchApp | `am start --user current -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n pkg/activity` | `startActivity` + `NEW_TASK`; needs "Display over other apps"; check `canDrawOverlays` before every launch and report an error instead of failing silently |
| OpenUri (link or intent URI) | link: `am start --user current -a android.intent.action.VIEW -d uri`; `intent:` URI: `am start --user current <uri>` (UNVERIFIED, S12) | link: VIEW intent; `intent:` URI: `Intent.parseUri` then `startActivity` + `NEW_TASK` (same overlay rule as LaunchApp) |
| Media play/pause, next, previous | `input keyevent` 85, 87, 88 | `AudioManager.dispatchMediaKeyEvent` (down and up) |
| ToggleDnd | `settings get global zen_mode`; 0 → `cmd notification set_dnd priority`, else `set_dnd off` (never `on`: total silence) | `NotificationManager.setInterruptionFilter`; needs DND access; apps targeting 15+ only control their own rule |
| ToggleTorch | UNVERIFIED (S10), hidden until proven | `CameraManager.setTorchMode` with `TorchCallback` |
| LockScreen | `input keyevent 223` (turns screen off; locking depends on lock delay) | not supported |
| Screenshot | `input keyevent 120` (test) | not supported |

- `OpenUri` has one text field, labelled "Link or intent URI" (approved 2026-12-09). Always require a scheme, compare it case-insensitively, and validate in the UI and again in the executor. Reject `file:`, `content:`, `javascript:`, `data:` as the top-level scheme.
  - **Link** (any other scheme, e.g. `https:`, `tg:`): VIEW intent as before.
  - **`intent:` URI** (format `intent:...#Intent;action=...;component=...;S.key=value;end`): parse with `Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)` in a try/catch; a parse error is a validation error. It may start an **activity only** (never broadcast, service or `selector`). Reject if: it targets this app's own package, its data URI uses `file:`, `content:`, `javascript:` or `data:`, or its flags include any `FLAG_GRANT_*_URI_PERMISSION`. Ignore any `launchFlags` it sets and use `NEW_TASK` only. Store the exact text the user typed; show the parsed action/component/package back in the UI so the user can see what will run.
  - Pass the whole URI to `am` as one list argument, never through `sh -c`. The UI cannot prove an intent resolves (package visibility hides other apps), so do not depend on `resolveActivity`; the Test button and exit code plus error output tell the truth, and a failed run shows the error text.
  - The text is typed or pasted by the user in the app only. It is never read from an incoming intent, notification or clipboard automatically, and the "when locked" switch stays hidden for it.
  - Unit-test the validator with accept and reject cases for every rule above. Shell execution of `intent:` URIs is UNVERIFIED (S12).
- `LaunchApp`: validate package/class names, store the resolved launcher activity. A mapping to an uninstalled app shows as broken and does nothing.
- Check exit code **and** error output for every command (`am` can print errors with exit code 0). Never retry an action automatically.
- Unsupported actions are disabled in the picker; existing unsupported mappings are kept, marked inactive, never silently changed.
- Every action has a "Test" button. Overlay permission is only for the launch exemption; draw no overlays.
- DND paths are UNVERIFIED (S10 shell, M3 app).

## 10. Screen and lock policy
Screen off or AOD: ignore the press. Screen on and locked: run only if `allowWhenLocked` is set and the action is Media* or ToggleTorch. Unlocked: run. UI hides the "when locked" switch for other actions and executors enforce it.
Backend B has no state at key-down, so while the reader runs the service registers runtime receivers for `SCREEN_ON`, `SCREEN_OFF`, `USER_PRESENT` (unregister on stop), records uptime at receipt, and reads `isInteractive` / `isKeyguardLocked` at report time and again before executing. Drop a press if `SCREEN_ON`/`SCREEN_OFF` arrived after its `downTime`; treat it as locked if `USER_PRESENT` arrived after it. Broadcast timing against log lines is UNVERIFIED; test in M5, and if unreliable stop and ask.

## 11. UI and milestones
**Screens:** Home (master switch, active backend, honest status card with next step, three gesture rows: Short press, Double press, Press and hold); action picker (app picker with search, URI field with validation, "when locked" switch); Backend (choose A or B, live requirement checklist; warn that A needs debugging on and B grants full log access and needs consent after restarts); Timing (two sliders, reset); Diagnostics (parsed events in memory only, counters of events discarded as stale with a "presses dropped, clock jump?" warning, versions, "copy report" without raw log lines). Material 3, light and dark themes with a theme toggle (approved 2026-12-09, updated 2026-12-10: an icon button in the Home top bar toggles Light/Dark on single tap and saves the choice in DataStore; tap and hold opens a popup card with Light, Dark, and System; first launch follows the system setting; no 3-dot overflow menu), edge-to-edge, strings in resources, 48 dp targets, loading/empty/error states. App list via `<queries>` for MAIN/LAUNCHER, never `QUERY_ALL_PACKAGES`.
**Errors** each say what happened, why, and one fix.
**Setup guide screen** (opened from the Backend screen and from any NeedsSetup status). In-app only: no web links (there is no `INTERNET` permission) and not a swipe-through tutorial. A live checklist with one tab per backend. Each step is a card with a status (done / current / waiting / blocked) taken from the same checks as the Backend checklist, one sentence, and one button that does the step or opens the right system screen. Re-check on every resume. Step 0 (both backends): the user confirms with a checkbox that the stock Plus Key action is None (cannot be detected). Backend A: (1) USB debugging on, button opens Developer options; (2) start Shizuku/Nightzuku, button opens it; (3) "Grant permission" calls `requestPermission` from the tap and the Shizuku dialog appears by itself ("Allow all the time"); if blocked by "don't ask again", show how to enable the app in the allowed-apps list with an "Open Shizuku" button; (4) press the Plus Key once to confirm. Backend B: (1) show the `pm grant` command with a copy button (run once from a computer or a Shizuku shell; the app cannot grant it to itself) followed by force-stop; (2) reopen the app; (3) keep the screen open and tap Allow on the Android log-access dialog; (4) press the Plus Key once.
**Manifest permissions:** `READ_LOGS` (`tools:ignore="ProtectedPermissions"`), `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `SYSTEM_ALERT_WINDOW`, `ACCESS_NOTIFICATION_POLICY`, plus Shizuku's merged entries. Nothing else without approval. Exported: MainActivity only (must not start actions from intent extras), ShizukuProvider (as above), and the torch `ActionReceiver` (DUMP permission) only if S10 requires it; it acts only when enabled, backend is SHIZUKU and screen/lock rules pass. PendingIntents explicit and immutable.

| # | Milestone (each needs approval) | Done when |
|---|---|---|
| M0 | Spikes S0–S2, no app code | results in section 13 |
| M1 | Project skeleton, theme with toggle, Home with fake status, DataStore | installs; no forbidden permissions |
| M2 | GestureEngine + all tests in section 6 | tests pass |
| M3 | App executors, pickers, Test buttons | each supported action works from Test |
| M4 | Backend A (S3–S8, S10, S12) | all three gestures work with app swiped away |
| M5 | Backend B (S9, S11) | works after consent; denial and death shown correctly |
| M6 | Switching, reboot, update, errors | acceptance list passes |
| M7 | Release build, battery test, polish | definition of done met |

## 12. Spikes (prove before relying)
| ID | Question | How / pass |
|---|---|---|
| S0 | Android version, ABI | `adb shell getprop ro.build.version.sdk` and `ro.product.cpu.abi` |
| S1 | Raw events | `adb shell getevent -pl`, then `getevent -lt <node>`; short, double, long press. Record every stock Plus Key setting (all None). Pass: down and up seen, and the press does not wake the screen (if it does, stop and ask) |
| S2 | Log line | **Spearhead runs this** (file holds private data). With all stock actions None, outside the repo: `adb logcat -b all -v epoch -v uid > keylog.txt`, press keys in: home screen, a full-screen app, lock screen, screen off. Stop with Ctrl+C, search `735` himself, remove personal data, share only those lines. The agent MUST NOT open the full file. Record tag, buffer, uid, down/up, duplicates, time fields, delay per state. If no line exists with stock = None, Backend B is not viable: stop and ask |
| S3 | Shizuku API works with Nightzuku | binder, permission dialog, UID; merged manifest has provider, `API_V23`, `V3_SUPPORT` |
| S4 | UserService reads the node | direct read with `Os.poll`; stop/restart leaves exactly one reader; app UID obtainable; single-instance guard |
| S5 | Screen/lock state in UserService | correct in on, off, locked, AOD |
| S6 | Daemon survival | swipe away, force stop, 8 h idle, app update, Nightzuku stopped, access revoked or paused, legacy wire off, clear data, uninstall, reinstall with different signature. No action may fire after revoke or uninstall; if the daemon survives, stop and ask |
| S7 | Debugging toggles | effect of wireless debugging off, USB unplug, USB mode change |
| S8 | After reboot | Nightzuku auto-start; app rebind without opening |
| S9 | Logcat grant | survives reboot and update |
| S10 | Torch and DND from shell | works and stays on |
| S11 | Background launch on ColorOS | LaunchApp from another app and from home |
| S12 | `intent:` URI from the shell | `am start --user current '<intent uri>'` starts the right activity, with the app swiped away; check quoting, extras and error output; confirm the validator's reject cases |

If a spike fails with no working fallback, stop and report. Never work around a hard rule.

## 13. Verified facts (agent appends: date, spike, result)
- 2026-12-06, S1 (Spearhead, Termux rish shell, `getevent -lt /dev/input/event0`, no root): Plus Key is on event0, `EV_KEY BTN_TRIGGER_HAPPY32` (scan 735 = 0x02DF). event1 is another gpio-keys device (KEY_VOLUMEDOWN), so pick the node by key list (02df), never by name.
- 2026-12-06, S1: events are clean DOWN, SYN_REPORT, UP, SYN_REPORT. No repeat events while held.
- 2026-12-06, S1: normal short press 0.19-0.21 s; long hold 1.6-1.7 s.
- 2026-12-07, S1: fast taps last only 0.05-0.09 s, so the engine must not assume a minimum press length. Two double presses captured: gaps between first UP and second DOWN 0.087 s and 0.120 s (window 300 ms is fine). Hold of 1.30 s seen (above the 500 ms threshold).
- 2026-12-06, S1: with the screen OFF the key still sends events and does NOT wake the screen. The screen-off rule (section 10) is therefore required.
- 2026-12-07, S1: Spearhead confirms all stock Plus Key actions were set to None during these tests (so the events above are not affected by a stock action).
- 2026-12-09, S0 (Spearhead): `ro.build.version.sdk` = `36` (Android 16 confirmed), `ro.product.cpu.abi` = `arm64-v8a` (64-bit, so `input_event` is 24 bytes).
- 2026-12-10, M3 app executors (Spearhead, OnePlus Ace 6T / ColorOS 16): LaunchApp (with `canDrawOverlays` check), OpenUri, Media*, ToggleTorch (`CameraManager.TorchCallback`), and ToggleDnd (`NotificationManager.setInterruptionFilter` after granting DND access) all verified working from Test.
- 2026-12-10, S3/S4/S5/S6/S7/S10/S12 (Spearhead, OnePlus Ace 6T / ColorOS 16 + Nightzuku):
  - S3: Nightzuku delivers Shizuku binder, permission dialog opens on user tap, and shell UID works cleanly.
  - S4: Dynamic `getevent -p` (`gpio-keys` + `02df`) + direct `Os.poll` 24-byte `input_event` reader works; honest Unconfirmed -> Listening transition verified.
  - S5: Screen/lock detection in `ListenerUserService` works across screen off/AOD, locked, and unlocked states.
  - S6: All 3 gestures work with PlusKey Utility swiped away from recents; revoking permission stops firing within ~1–2 s.
  - S7: Wireless debugging ON alone works on ColorOS 16 even with USB debugging OFF.
  - S10 (DND & Torch): Shell `zen_mode` + `cmd notification set_dnd priority/off` works as intended on ColorOS 16. Shell `am broadcast` -> `DUMP`-protected `TorchActionReceiver` -> `TorchController` (`CameraManager.setTorchMode` + `TorchCallback`) verified working across Test, swipe-away, lock-screen allow/block, screen-off block, and even after Force Stop of PlusKey Utility.
  - S12: Shell `am start --user current <intent uri>` works as intended.
- 2026-12-10, S2 (Spearhead, OnePlus Ace 6T / ColorOS 16, all stock Plus Key actions None):
  - Tag `KEYLOG_PhoneWindowManagerExtImpl` (level `D`, writer UID `1000`, **`-b main`** confirmed for `overrideInterceptKeyBeforeQueueing` / `scanCode=735`; `PowerKey` uses `-b system`).
  - Exact line shape: `overrideInterceptKeyBeforeQueueing:KeyEvent { action=ACTION_DOWN|ACTION_UP, keyCode=KEYCODE_ACTION_BUTTON_CLICK, scanCode=735, metaState=0, flags=0x8, repeatCount=0, eventTime=<ns>, downTime=<ns>, deviceId=2, source=0x101, displayId=-1 },  keyguardOn = <bool>,  screenOn = <bool>, ..., canceled = false`.
  - Both `ACTION_DOWN` and `ACTION_UP` are logged reliably with sub-ms jitter and zero duplicates (14 presses = 14 DOWN + 14 UP across unlocked and lock screen `keyguardOn = true`; no lines emitted while screen off). Second tag `KEYLOG_Notify` logs `ACTION_DOWN` only and is ignored.
  - `eventTime` and `downTime` are `uptimeNanos` (15 digits, freezes during sleep), converted to ms via `/ 1_000_000L`.
  - Down/Up mode in Backend B approved by Spearhead on 2026-12-10.
- 2026-12-10, M5 / S9 (update) / S11 (Spearhead, OnePlus Ace 6T / ColorOS 16):
  - Backend B (Logcat) verified end-to-end on `-b main` in Down/Up mode: Android one-time log consent prompt opens from foreground tap, honest Unconfirmed -> Listening transition after real press, all 3 gestures work (Long fires while holding), lock-screen allow/block and screen-off ignore work, consent deny + 60 s retry + notification Stop work.
  - S9 (partial): `READ_LOGS` grant survives same-key reinstall/update without re-running `adb shell pm grant` (fresh foreground consent prompt still required as expected on Android 13–16). Reboot survival pending reboot test.
  - S11: Background app launch via Backend B works from Home and from inside another app on ColorOS 16 (with Display over other apps granted).
- 2026-12-10, M6 (Spearhead, OnePlus Ace 6T / ColorOS 16):
  - Backend switching Shizuku <-> Logcat works cleanly both ways with zero double-firing; unsupported Shizuku-only mappings (e.g. Lock screen) stay preserved and marked inactive on Logcat, and reactivate automatically when switching back to Shizuku.
  - `StopUnconfirmed` safety verified: stopping Nightzuku while Shizuku is active blocks disabling/switching to Logcat until Nightzuku is restored and **Check again** clears it.
  - Same-key update preserves remapping toggle state and `READ_LOGS` grant; uninstalling a mapped app shows `(app not installed)` properly.
- 2026-12-10, S8 (Spearhead, OnePlus Ace 6T / ColorOS 16 + Nightzuku, Shizuku backend): Reboot survival verified — when Nightzuku/Shizuku server comes back up after reboot, PlusKey Utility rebinds and triggers Plus Key actions automatically without needing to open the app.
- 2026-12-10, Sleep test (Spearhead, OnePlus Ace 6T / ColorOS 16): 10-min unplugged sleep tests passed — screen-off press → wait 10 min → unlock fires nothing; tap → lock → wait 10 min → unlock and press once within 1 s fires exactly one SINGLE.
- NOT yet proven: hardware GPIO wake-interrupt test (whether pressing the Plus Key in true unplugged deep sleep briefly wakes the CPU); S9 reboot survival (`READ_LOGS` + "Tap to resume" notification after reboot).

## 14. Acceptance, battery, done
**Acceptance (each backend):** short/double/long 20 tries each with no misses or doubles; rapid presses; screen off; AOD; locked allowed and blocked; **sleep test** (press with screen off, wait 10 min unplugged, unlock: nothing fires; tap, lock, wait 10 min, unlock and press once within 1 s: exactly one SINGLE); app swiped away; reboot; app update; Nightzuku stopped and restarted (A); consent denied, background kill, 60 s retry (B); switch backends both ways; target app uninstalled; permission revoked while running.
**Battery test:** unplugged, same conditions, two nights (PlusKey disabled, then enabled; Nightzuku in the same state both nights). `adb shell dumpsys batterystats --reset` before unplugging. Compare screen-off uptime vs realtime, battery drop, and wakelocks for our UID and for shell. Pass: no wakelock tagged by our code and no repeatable meaningful difference from baseline. Run each backend separately.
**Done:** hard rules hold; unit tests and lint pass (`./gradlew testDebugUnitTest lintDebug`); acceptance and battery test pass on the **release (R8)** build; merged manifest reviewed; README has setup, revert and troubleshooting. Keep one release signing key (never commit it); switching debug/release signatures needs an uninstall, which removes grants.
**Revert:** disable in app and confirm it stopped, revoke in Nightzuku, `adb shell pm revoke dev.spearhead.pluskey android.permission.READ_LOGS`, uninstall, restore stock Plus Key actions and developer settings.

## 15. References
Shizuku API https://github.com/RikkaApps/Shizuku-API (details checked against a fork copy, https://github.com/t3149/Shizuku-API; re-check upstream) · Shizuku setup https://shizuku.rikka.app/guide/setup/ · Nightzuku https://github.com/kerneldroid/Nightzuku and https://github.com/kerneldroid/nightzuku-api · AOSP LogcatManagerService https://android.googlesource.com/platform/frameworks/base/+/cb612e4f8b84/services/core/java/com/android/server/logcat/LogcatManagerService.java · Background starts https://developer.android.com/guide/components/activities/background-starts · getevent https://source.android.com/docs/core/interaction/input/getevent
