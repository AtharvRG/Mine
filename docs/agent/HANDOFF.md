# HANDOFF: Physical Reboot Persistence + NIM Live Suite + 159/159 Moto G73 Device Gate Green
Date: 2026-12-06 02:55 IST
Status: REBOOT PERSISTENCE VERIFIED ON MOTO G73 (`ZD2229P46Y`, Android 14 / SDK 34) + ALL SUITES GREEN

## What Changed Since Prior Baseline
- No code changes were needed after `1b8cbc1` (`67f85b8`, `c1ee394`, `fc2b17d` intact).
- Executed user-approved physical restart test on `moto g73 5G` (`ZD2229P46Y`) and recorded verification in `docs/agent/STATE.md`, `TASKS.md`, `LEARNINGS.md`, and `HANDOFF.md`.

## Verification Evidence
### Physical Reboot Persistence (`2026-12-06`, `moto g73 5G`, USB `ZD2229P46Y`)
- Pre-reboot state: verified `dumpsys alarm` (`ACTION_SWEEP`, `ACTION_PREPARE_QUOTE`, `ACTION_AGENT_WAKEUP`), single USB ADB transport (`ZD2229P46Y`); user created 5-min reminder `r_n_33fd22df-b70a-47a6-adf4-3052d8e9d6c2` (`fire_at = 1796505369880` = `2026-12-06 02:46:09.880` IST) and restarted the phone around `02:45` (`guard_bash.py` blocks direct agent `adb reboot`), unlocking at `02:47:35` (`uptime: 02:49:30 up 3 min`, `sys.boot_completed=1`).
- Post-unlock recovery & alarm delivery: `BootReceiver` / `ReliabilityManager.runSweeper()` recovered the overdue reminder across reboot, `AlarmReceiver` posted & rang `StatusBarNotification id=-490138654` (`javaHash("r_n_33fd22df-b70a-47a6-adf4-3052d8e9d6c2") == -490138654`, `channel=mine_reminders_v3`, `category=alarm`, `fullScreenIntent`, `actions=3` in notification archive after dismissal), and retired the DE row (`WAL-merged direct_boot_alarm: []`, `direct_boot_fired: []`).
- Post-reboot `dumpsys alarm` re-arm: `com.anchor.mine.alarms.ACTION_SWEEP` (`03:47:56.449`, `3600000ms`), `com.anchor.mine.quotes.ACTION_PREPARE_QUOTE` (`04:00:00.000`, `flags=0x20`), and both `com.anchor.mine.ACTION_AGENT_WAKEUP` (`07:00:00.000` and `10:00:00.000`, `flags=0x5`, `exactAllowReason=policy_permission`) cleanly armed.

### Previous Post-Final-Edit Suite Totals (`67f85b8`, `c1ee394`, `fc2b17d`)
- `:core:test`: **846/846** (`130` suites, `0` failed, `0` skipped)
- `:app:testDebugUnitTest`: **60/60** (`14` suites, `0` failed, `0` skipped)
- `:app:connectedGateFixtures`: **4/4** (`py_compile` clean)
- `:app:lintDebug` & `:app:lintRelease`: **0 errors** (`4` expected warnings, `121` info/none each)
- `:app:compileReleaseKotlin` & `:app:minifyReleaseWithR8`: 2 DEX (`16,122,680` bytes), release `BuildConfig.java` free of `LIVE_*`, `0` `nvapi-` key hits in DEX.
- `:app:connectedDebugAndroidTestVerify`: **159/159 passed** (`0` failed, `0` skipped, XML, `exitCodeFile: "0"`).
- `@LiveTest` on Moto G73 (`O1SetAlarmLiveTest` + `LiveSmoke15Test`): **2/2 PASSED** (`73.096s`) against NVIDIA NIM (`nvidia/nemotron-3.5-super-vl-120b-a12b`).
- `python -u scripts\test_live_models.py`: **exit 0** (`keys=6/6 ok`, `models=4/5 passed`).

## Current Failing Tests
- None across CI, connected device gate, or Android `@LiveTest` suites (note in host probe `scripts/test_live_models.py`, `model4` exhausted 1200 reasoning tokens on scenario 2 CREATE JSON).

## NOT VERIFIED
- Pre-unlock Direct Boot fire (`LOCKED_BOOT_COMPLETED` / `DirectBootAlarmStore` while still locked before first unlock) and a future (non-missed) `setAlarmClock` surviving reboot to ring on time post-reboot (due time `02:46:09` elapsed prior to unlock at `02:47:35`).
- Signed `:app:assembleRelease` (`RELEASE_STORE_FILE` unset per P0-2).
- Physical vibration motor (hardware damaged on Moto G73) and `LiteRtEmbedder` native `.litertlm` C++ token pooling (`HASH_VERSION = "hash-projection-v1"` uses deterministic `SemanticProjection`).
- Proprietary font (`Novaform`, `Tangeren Bold`) redistribution rights prior to public binary/source release per Blueprint 94 §3.4.

## Open Decisions & Exact Next Step
- Optionally test a future non-missed `setAlarmClock` surviving reboot + pre-unlock Direct Boot if desired (set reminder ~7+ min out, restart, wait on lockscreen or unlock before due time).
- Verify proprietary font (`Novaform` / `Tangeren Bold`) redistribution rights before public release, and set `RELEASE_STORE_FILE` in `local.properties` when ready for signed `:app:assembleRelease`.

## Traps for the Next Run
- `guard_bash.py` blocks `adb reboot` directly (`adb\s+.*\breboot\b`) — developer must trigger device restart externally.
- When inspecting SQLite DBs via `run-as com.anchor.mine cat`, copy `-wal` and `-shm` alongside `.db` before querying in Python.
