# Position reports

Agreed with the owner on 2026-11-30, after reports had stopped without anything saying so. Built in app 0.6.9 and companion 0.10.0.

## What the parent's choice means
- **GPS** is "the best available, GPS preferred": every source the phone has is asked (GPS, Android's combined source, network). A search lasts 90 s and
  stops early for a GPS position, or any within 30 m. **Low accuracy** never asks GPS and searches for 30 s. **Off** reports nothing.
- "Where to?" keeps the phone's location switch on for finding the way. It does not change what is reported (until companion 0.10.0 it forced GPS).
- The best new position wins (GPS's own, else the smallest circle). With nothing new, the newest one Android had kept is sent, **with the time it was taken**.

## Every search is reported
`locTry` in the sync: `{t, r: fresh|old|none, mode, why: timeout|off|permission|no_source|error, secs, prov, acc, taken, seen, used, src}`; `seen` and `used`
are satellites; `src` and `state.locSources` say whether GPS, network and the combined source are on, off or absent. The companion keeps the newest 20
(`hub/location-tries.js`). The words are in `page/location-text.js`. Both lists wait on the phone until a sync is answered.
A position is `[taken, lat, lon, accuracy, source, mode, kept]`; the companion and Home Assistant use the first six. The phone's sending goes by `kept`,
because an old position can be kept after newer ones were sent.

## What makes it arrive (each of these failed once)
1. **Its own timer number.** The reports and the companion check-in both used PendingIntent number 3 on `AlarmReceiver`, so each replaced the other:
   `TimerIdGuardTest` now refuses a shared number. This, not only the restart fault fixed in 0.6.5, is why reports stopped.
2. **An exact timer.** An inexact one was held back 37 minutes in a forced deep sleep.
3. **Radios up for as long as the job takes** (`core/CheckWindow.kt`): the search plus 45 s, then 150 s for sending.
4. **Wi-Fi left on while resting** in a mode that reports ([radios-per-mode.md](radios-per-mode.md)): in deep sleep it could not reconnect once off.
5. A wake lock for the search and sending; the broadcast is let go at once (it would not last a 90 s search).
6. Updates and restarts set the timer up again (`core/LocationPlan.kt`).

## Track now (app 0.6.11, companion 0.12.0)
Agreed 2026-11-30: a parent asks for 5 to 60 minutes (extend or stop; three hours at most in all). It works with the mode's Location off. The phone shows
**nothing** about it (the owner's choice for a family's own use: the UK Children's Code, standard 11, asks for an obvious sign where it applies, so look
again before offering this to others). No extra check-ins: the request goes with the next one and lapses after an hour. The phone starts the clock when
it hears, stops by itself on time, and carries on after a restart.

- Rules: `core/FollowPlan.kt` and `hub/follow.js`; the phone's side `Tracker.kt`; the words `page/follow-text.js`.
- `/api/follow`, every 15 s while tracking: signed like a check-in but over `follow:<payload>`; body `{follow:{id,state,left,ran}, loc, locTry, battery}`;
  the answer `{follow:{id,mins,stop}, rev}`. A check-in carries `follow` both ways too. The companion keeps tracking state in `meta` (`follow:<did>`), apart
  from the phone's history, so an update writes only a few rows. Worked out for Cloudflare's free plan (limits read 2026-11-29, docs/check-in.md: 100,000
  requests and 100,000 rows written a day): one tracked phone makes about 240 updates an hour at about 4 rows each (about 1,000 rows), plus about 360
  page requests an hour for each parent page open. Estimated, not measured.
- While tracking: a wake lock, Wi-Fi and mobile data forced on (`RadioInputs.tracking`), the location switch on, GPS, combined and network listening.
- **Not solved:** with a mode's Location **off**, resting still switches Wi-Fi off, and in a forced deep sleep it did not reconnect (see above). A phone
  with no mobile data in that state cannot check in, so it cannot receive a request until it wakes.

## Map pictures
`page/map-tiles.js`. OpenStreetMap refuses web pages that send no `Referer` ("403 Access blocked"; its tile usage policy, read 2026-11-30, forbids a
referrer policy that withholds it). The page's own policy stays `no-referrer`; tile pictures alone use `referrerPolicy: "origin"`, which sends the
companion's address and nothing else (the owner agreed). Read a service's usage rules before sending a new page to it; tests that block tiles cannot
show a refusal, so check the request headers.

## Testing it
Pair an emulator with a local companion (a temporary debug-only build: plain HTTP to 10.0.2.2 and a command that calls `WorkerLink.start`; do not commit).
`dumpsys battery unplug`, screen off, `dumpsys deviceidle force-idle`. To end forced sleep use `dumpsys battery reset`, wake, then
`dumpsys deviceidle disable all` and `enable all`. Silent or rough sources: `appops set com.android.shell android:mock_location allow`, then
`su 2000 cmd location providers add-test-provider gps` (and `network`, `fused`), `set-test-provider-enabled`, `set-test-provider-location ... --accuracy 800`.
Watch several reporting cycles, not one: the shared-number fault let the first report through.
