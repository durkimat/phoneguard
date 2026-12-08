# Find my phone, messages and status fields

Three things the companion can ask the phone for, all in the app's `appCommands` (the same list as app installs).

## Commands

| Kind | Fields | What the phone does | Recorded as |
|---|---|---|---|
| `ring` | `id`, `seconds` (1-120, default 30), `at` (epoch ms) | Sounds the high beep on the alarm stream at full volume, vibrates, lights the screen over the lock screen, shows "Ringing: someone is looking for this phone". Any key, or "Found it", stops it. Ignores silent and vibrate. The owner's alarm volume is put back afterwards (and at the next start if a restart cut the ring short). | `done` "rang" |
| `message` | `id`, `text`, `from` (may be empty), `at` (epoch ms) | Wakes the screen and plays the text alert (silent still means silent). Shows "From <from or Home>" over the home screen with OK; several show one after another. Also listed in Notifications. | `done` "shown" |

Each `id` is handled once. Failures say why: `too old` (a ring older than 1 hour, a message older than 24 hours), `in a call`, `already ringing`, `no text`.

Commands are handled as soon as the phone gets them, not behind app downloads, Wi-Fi or battery rules.

## Privacy

- The message text is never written to the log (the log says "message shown").
- Once handled, the text is blanked out of the stored settings. It is held in memory until shown, and the Notifications entry stays until the owner clears it.

## Status fields (every sync, in `state`)

| Field | Values |
|---|---|
| `charging` | true when something is plugged in |
| `plug` | `ac`, `usb`, `wireless` or `""` |
| `net` | `wifi`, `mobile` or `none` (the active network) |
| `alarm` | epoch ms of the next alarm (own alarms in this mode, a snooze, or the system alarm clock), or 0 |
| `ringer` | `normal`, `vibrate` or `silent` |

## Code

- `core/LiveRules.kt`: the age rules, the parsing limits and the status mappings (tested in `LiveRulesTest`).
- `live/LiveCommands.kt`: the handler, the message queue, the status fields and the alarm-volume restore.
- `alarm/Ring.kt`: `RingService` plays a `ring` the same way as an alarm, with no snooze and a fixed length.
- `launcher/LauncherModel.kt` and `NokiaSkin.kt`: the message pop-up (`okOnly`) and the ring screen.
