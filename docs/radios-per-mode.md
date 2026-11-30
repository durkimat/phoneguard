# Radios per mode (design v2; Wi-Fi, Bluetooth and the Connections screen built 2026-11-09)

Piece 9 of [power-and-memory.md](power-and-memory.md). This replaces the first draft after the owner's simplification: one switch per mode, no
separate "check in" setting, the child's own choices respected, and the child gets a mobile data control (flight mode was considered and dropped).

## The idea in one paragraph
In a mode with **Radios sleep when locked** on, Wi-Fi, mobile data and Bluetooth go off once the phone has been locked for a while and nothing is
obviously using them. They come up briefly when a location report is due, and come straight back when the phone is unlocked, **to whatever the child
had them set to**. The point is School (phone hardly touched) and then idle hours in the other modes. A phone that is being used pays no penalty.

**Changed 2026-11-30 (app 0.6.9): a mode that reports location keeps Wi-Fi on while resting.** Android does not look for networks in deep sleep, so Wi-Fi
that had been switched off did not reconnect when switched on for a report: in an emulator forced into deep sleep, every send failed for the whole window,
and with Wi-Fi left on every send worked. Bluetooth and mobile data still rest; a window still brings data up if Wi-Fi is not connected. The radio log
says "resting, Wi-Fi kept on for location". Also from then: the check-in window lasts as long as each job needs (`core/CheckWindow.kt`: a position
search plus 45 s, then 150 s for sending), not 90 s whatever the job, and position reports use an exact timer (an inexact one was held back 37 minutes in
deep sleep). Not measured: the battery cost, and anything on the J36 or with a SIM.

## Parent setting (HA, per mode, Power and memory)
One new setting: **Radios sleep when locked**: off or on. Nothing else.
- The delay reuses the existing `screen_off_min` (the minutes after the screen goes off before the idle saver acts; default 5), so both savers act together.
- The check-in rhythm is not a setting: it is the mode's **location report interval** (`loc_every`), because that is the reason to be online.
  - Live location (0) means the radios never sleep in that mode.
  - Location off in a mode: fall back to the WhatsApp check (30 or 60) if on, else a fixed 60 minutes so HA can still reach the phone. Never longer.
  - Shortest interval 15 minutes (Doze lets allow-while-idle alarms through about once per 9 minutes).
- Default: on in every mode, including Day (parents can switch any mode off). A locked, silent phone gains nothing from live radios. The cost is that WhatsApp and "sync now" wait for the next window, as with the existing 30 and 60 minute settings.

**Changed 2026-11-26 (app 0.5.2, companion 0.8.13):** the delay no longer reuses `screen_off_min`, which also decides when apps are closed. It is its own
mode setting, `radios_after_sec` (phone: `radiosAfterSec`), 1 minute by default and 30 seconds at the shortest, and is sent to the phone only when it differs.
The Home Assistant edition has no control for it yet, so its phones use 1 minute.

## The child's own settings are the "intent"
The phone remembers what the child wants for each radio: **intent** (on or off). Sleeping never changes intent; it only suspends the radio.
- Intent changes when the child toggles a radio in our screens, or Android's own settings change a radio while we are not sleeping it. We keep a flag for "we switched it", so our own switching is never mistaken for the child's choice.
- Unlock (`ACTION_USER_PRESENT`): every radio whose intent is on comes back at once. A radio the child switched off stays off. Screen on but still locked does not count; unlocking does.
- Wi-Fi reconnects to the saved network by itself. Bluetooth reconnects to the last device by itself in most cases.

## When it must not sleep (locked but obviously in use)
Android always has background noise, so network traffic is not a good test. Use explicit signals only:
- Charging. (The saving is pointless and this keeps updates and fast syncs working overnight.)
- A call in progress, or ringing.
- Media playing: an active media session in the PLAYING state, or `AudioManager.isMusicActive()` (Spotify here, or anything else).
- Audio actually playing to a Bluetooth device, or a call routed to one. A device that is merely connected (an Alexa, a car, a watch) does not hold anything: Bluetooth is switched off like the rest and the device reconnects after unlock. Test: `AudioManager.isMusicActive()` or an active call while A2DP/HEADSET is connected, so playing music is already covered by the media rule and this adds the call-over-headset case.
- Hotspot or tethering on.
- Our own downloads or app updates running; the first minute after boot; the phone being set up or released.
- A grace period of `screen_off_min` after the screen goes off, so the last sync or a message being sent can finish.

Later, if real use shows holes, a traffic-rate test can be added (for example more than a set number of KB a minute for two minutes) using measured numbers from the power diary, not guesses. Not in version one.

## Check-in windows (location reports)
1. An exact allow-while-idle alarm at the next report time.
2. Wi-Fi first if a saved network exists (cheaper); if not connected in 20 s, mobile data.
3. Work: HA sync, WhatsApp check if due, location report, any queued command results.
4. Back to sleep when the work ends, or at 90 s at the latest. Three failed windows in a row: stay on until the next unlock and log it, so a bad network can never strand the phone.
5. A radio the child switched off is **still** used for a window in a mode that reports location. The parent's location setting is the point of the mode, and switching a radio off should not defeat it. The window lights the icon briefly; the child's intent is unchanged.

## What the child sees: icons, where to find it
### Status icons: three states plus "off"
Today an icon is solid (connected) or faint (on, not connected), and absent where a mode hides it. Add a fourth: **off**, drawn faint with a **diagonal slash** (lower left to upper right, full ink, the same stroke weight). So:
| Icon | Connected | On, not connected | Off |
|---|---|---|---|
| Wi-Fi | solid | faint | faint + slash |
| Bluetooth | solid | faint | faint + slash |
| Mobile data (new, x 66 to 100, between signal bars and Wi-Fi) | solid two small arrows, up and down | faint arrows | faint arrows + slash |
| Signal bars | as now (bars are voice/SMS, not data) | | |

While a radio is merely **sleeping** the icon shows "off" too, but nobody sees that: sleep only happens locked and the icons come back at unlock. If the phone is unlocked while a radio is still waking up the icon shows faint (on, not connected) for a few seconds, which is honest.

The icons are tappable already (Wi-Fi opens its screen); extend the same to Bluetooth and the new data icon, and make the signal bars open Connections.

### One place for it: Settings > Connections
Settings already has 10 rows, so do not add three more. Replace the **Wi-Fi** and **Bluetooth** rows with one **Connections** row, which opens a short list (flight mode was dropped on 2026-11-09: no supported route, and the workaround was rejected):
```
Connections
1 Wi-Fi: On        (opens the Wi-Fi screen, as now; its first row toggles)
2 Bluetooth: On    (opens the Bluetooth screen)
3 Mobile data: On  (OK toggles)
```
Why this and not the alternatives:
- Four more Settings rows would push the settings list long; this is net one row fewer.
- A separate top-level menu entry clutters the main menu the parent has carefully trimmed.
- It is not hidden: Connections is the same place people look on any phone, and the status icons are one-tap shortcuts into it.
- Wi-Fi and Bluetooth keep their own screens because they have lists (networks, devices); mobile data is a plain switch, so they toggle in place. The row text shows the state, so the difference needs no explanation.
- When the mode has radios sleep on, a one-line footer on Connections says **"Radios rest while locked"** so the child understands why they went off, and that unlocking brings them back.
- A digit key per row, like the other menus. Existing digit habits for rows after Wi-Fi move up by one; acceptable.

## How it is done (to prove first with the phone on adb)
| Radio | Route | Risk |
|---|---|---|
| Wi-Fi | `WifiManager.setWifiEnabled` (the code already uses it) | Low |
| Bluetooth | `BluetoothAdapter.enable/disable` (already used) | Medium: may be refused on newer Android. Fallback for sleeping only: none; if it refuses, skip Bluetooth and log it. |
| Mobile data | We hold WRITE_SECURE_SETTINGS (Enforcer already checks it). Try `Settings.Global "mobile_data"` and, if that is ignored, `TelephonyManager.setDataEnabled` through the device-owner route, then a ROM-specific route | High: the spike decides. If nothing is safe, data is simply not switched and the data icon and row are hidden. |

Spike (an hour, phone connected): each of the four, switch off and on from our app, time how long each takes to come back, and confirm the phone is still
reachable for calls when only data is off. Also confirm what Android does to Wi-Fi when Wi-Fi sleep and Doze interact.

## Fit with the code
- `Config.Mode` gains `radiosSleep: Boolean`; `Effective` carries it (like `idleMin`). HA: one new key `radios_sleep` in `LOCKDOWN_KEYS`, a toggle in the mode editor, dry-run switch like the idle saver.
- `RadioPolicy` (pure, unit-tested like `Engine`): inputs are mode flag, locked or not, minutes since screen off, keep-awake reasons, intent per radio, time to next report; output is the wanted state per radio and the next wake time.
- `RadioManager` applies it, holds the intent store, owns the alarm and the window, and writes every change and its reason to the power diary.
- `HomeInfo` gains `data` (-1 hidden, 0 off, 1 on not connected, 2 connected); `NokiaSkin.statusLine` draws the slash and the new icon; `LauncherModel` gets the Connections screen.
- `WifiControl` and `BluetoothControl` must cope with being switched off underneath their screens (lists empty, "Off").

## Measuring
- Power diary additions: radio states, sleep time per radio, windows run, windows failed, reason a radio was held on.
- First: one School-like night with everything on and one with Wi-Fi, Bluetooth and data off by hand, same charge. If the gap is small, stop.
- HA report: radio on-time per day, windows, failures, estimated saving.

## Order
1. Spike and baseline.
2. Status icons (slash, data icon) and Connections with the data row, so the child controls exist even before sleeping does (useful on its own).
3. `RadioPolicy` and tests; `RadioManager` in dry-run (logs what it would do).
4. Go live for Wi-Fi and Bluetooth, then data if the spike allowed it.
5. HA toggle and report.

## Decisions (owner, 2026-11-09)
- A radio the child switched off **does** still come up for a location window in modes that report location.
- (Flight mode was discussed here and later dropped; see the spike results.)
- **Day mode may use radio sleep too**: the saving applies whenever the phone is locked and nothing is playing, in any mode. Default is on in every mode (parents can switch a mode off).
- **Live tracking (loc_every 0) switches sleep off for that mode.** There is no separate "track now" request today: HA's only wake-up is the "sync now" nudge (a push through the Companion app), which cannot reach a phone whose data and Wi-Fi are off, so it is delivered at the next window. If a parent-triggered live tracking request is added later it needs the same rule: it waits for the next window (so it must be allowed to wait, with HA showing "waiting for check-in 14:30"), and once the phone is reached it holds the radios on for the length of the live session.

## Spike results (2026-11-09, test phone: DumberOS, Android 14, no SIM, our app is device owner)
Run from our own app through the debug-build command channel (`DBG radio-wifi|radio-bt|radio-data|radio-air`).
| Switch | Result |
|---|---|
| Wi-Fi on/off | Works. Settles in 0.25 to 0.5 s. |
| Bluetooth on/off | Works through `enable()/disable()` with no refusal. Settles in 0.5 to 0.8 s. |
| Mobile data | `Settings.Global mobile_data` can be written and holds (`putInt` true, reads back). `TelephonyManager.setDataEnabled` is accepted without error. **Not provable here:** there is no SIM, so `isDataEnabled` stays false whatever we do and we cannot see traffic stop. Needs a phone with a SIM before we rely on it. |
| Real flight mode | **Not available.** The setting can be written, but the broadcast that makes the radios obey is refused (`SecurityException`), and `ConnectivityManager.setAirplaneMode` is refused too. Writing the setting alone is unreliable: Bluetooth followed it (off, and back on when cleared) but Wi-Fi ignored it. Do not use it. |

Consequences for the design:
- Wi-Fi and Bluetooth sleep can go ahead as specified.
- **Flight mode is dropped** (owner, 2026-11-09): no supported route, and driving Android's Settings screen was judged a hack not worth having. The child keeps the individual switches: Wi-Fi, Bluetooth and mobile data.
- Mobile data work waits for a SIM phone. Build everything else so a missing or failing data switch just hides the data icon and row (the data route reports `unsupported` on no SIM).
- The phone's radios were returned to how they were found (Wi-Fi off, Bluetooth off, airplane off, mobile_data 0).

## Built (2026-11-09)
- `core/RadioPolicy.kt` (pure, 8 tests) decides; `net/RadioManager.kt` gathers the inputs and applies the answer. HA: one switch per mode, `radios_sleep`, default on in every mode (card row "Radios sleep when locked"). The delay reuses `screen_off_min`; live location (every 0 minutes) stops the mode sleeping. The existing dry-run switch (`idle_dry_run`) makes it log only.
- Windows: the HA sync (poll and nudge), the position report and the WhatsApp check each open a window (`RadioManager.begin/end`); the radios come up, the job waits for a network (up to 20 s), and 5 s after the last job ends they rest again (90 s at most).
- The child's choice (intent) is remembered per radio; the first time the manager runs it copies how the radios are, so nothing the child had off is switched on. A change we did not make is taken as the child's choice.
- Keeps on: charging, a call, music (Radio or `isMusicActive`), a hold from a job, the first minute after the process starts.
- Connections screen replaces Wi-Fi and Bluetooth in Settings (Wi-Fi, Bluetooth, Mobile data when there is a SIM); status line shows each radio solid (connected), faint (on, no connection) or faint with a slash (off), and a new data symbol on SIM phones. Taps on the symbols open Connections or Bluetooth.
- Verified on the test phone (no SIM, unplugged by `dumpsys battery unplug`): the radios rest after the grace period; a nudge opened a window, Wi-Fi came up, the sync succeeded in 11 s and Wi-Fi rested 5 s after; a sync with the radio asleep failed with an unknown host (so the rest is real); a Bluetooth change from outside was kept as the child's choice.
- Not verified: restore at unlock (the phone was locked), the new symbols and Connections screen on the phone itself, mobile data (needs a SIM phone), hotspot as a keep-on reason (not implemented), "Radios rest while locked" footer (not implemented), a diary of radio on-time in PowerLog (only log lines so far), Bluetooth audio held only while playing (music rule covers it).
- Verified later the same day with the phone unlocked: the new symbols (Bluetooth slashed when off), Connections, tapping the Bluetooth symbol, Browse (Popular in the UK) and playing a result with the station's own "now playing" text; the radios rest after the grace period and come back at unlock (`unlock; inUse=true` in the log) with Bluetooth staying off as the child had it.
- Two fixes found by testing: the rest period now counts from the later of the screen going off and the last time the phone was seen in use (a late screen-off broadcast had restarted it), and a change of radio state only counts as the child's choice when the phone is unlocked in use, not just started, and not within 20 s of our own change (a stray event had wrongly recorded Wi-Fi as switched off for good).

## The radio log (2026-11-26)
So a parent can check that the radios do go off. `core/RadioLog.kt` and `net/RadioDiary.kt`: a line whenever the lock, a radio or the reason changes, with
Wi-Fi, Bluetooth and mobile data **read back from the phone** 3 s after any switch. It goes with each sync (`radios` in the payload; kept 3 days) to the
companion, which shows it under Battery and power saver (`hub/radios.js`): time locked, time with everything off, what kept a radio on, and a warning if
one was on while the reason was `resting`. A line usually arrives one check-in late, because the sync itself wakes the radios. The page cannot see a
radio that changes without Android telling us, and a silence of over 6 hours (phone off) is not counted.

Also fixed then: nothing looked again when a quiet hold ended (music stopping, a download, the first minute after start), so the radios could stay on until
the next check-in. While held and locked they are now checked every minute. The wait itself uses an exact alarm, and a short wake lock covers the switching.
A radio that comes back on while the phone is locked is now rested again.

Checked on the emulator, 30 s delay, unplugged, PIN set: off between 30 and 35 s after the screen went off, still off 90 s on, back at unlock, and the log
said so. Not checked on the J36, nor with mobile data (the emulator run had no SIM).

