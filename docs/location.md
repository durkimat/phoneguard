# Position reports

Agreed with the owner on 2026-11-30, after reports had stopped without anything saying so. Built in app 0.6.9 and companion 0.10.0.

## What the parent's choice means
- **GPS** is "the best available, GPS preferred": every source the phone has is asked (GPS, Android's combined source, network). A search lasts 90 s and
  waits for GPS to settle (below; until app 0.6.13 it stopped at the first GPS position, or any within 30 m). **Low accuracy** never asks GPS, searches
  for 30 s and takes the first answer. **Off** reports nothing.
- "Where to?" keeps the phone's location switch on for finding the way. It does not change what is reported (until companion 0.10.0 it forced GPS).
- The best new position wins (GPS's own, else the smallest circle). With nothing new, the newest one Android had kept is sent, **with the time it was taken**.

## Letting GPS settle (app 0.6.13, companion 0.13.0)
Agreed 2026-12-01. First positions on the J36 were seen 40 to 80 m out while claiming about 10 m; Track now settled onto the right spot, and ordinary
reports soon afterwards were right too. That points to sending too early, but does not prove it: the receiver having just collected satellite data may
explain the later ones. Rules in `core/Settle.kt`, starting values to be judged from the record: from the first GPS position listen at least 20 s; stop when the positions of the last 8 s (at 4 or more different seconds, over 5 s or more) lie within
the newest one's claimed accuracy (held between 10 and 30 m) and the claim is no longer improving (by more than 2 m and 15%). The 90 s limit still ends
the search. **What is sent comes only from the last 8 s**, so an early position claiming too much is never chosen. Each report carries `settled` and
`first: {acc, apart, wait}` (the first good position's claim, its distance from the one sent, and the seconds between); the companion shows them, with
the last few under "How recent GPS searches settled". `apart` compares two readings, not the true place. Positions can agree and still be wrong.
A moving phone will usually run to the limit. Cost: GPS on for at least 20 s longer in each report; not measured on the J36.
Track now, Live reports and low accuracy are unchanged, except for the source rule below.

**Only GPS counts (app 0.6.14).** A network or combined position never ends a GPS search early or counts towards settling, however close it claims to
be: once a phone has a network location source, a Wi-Fi estimate near 25 m would otherwise end the search before
GPS answered, and Android's combined source can carry that estimate under its own name. With no GPS position by the limit, the closest network or
combined estimate is sent as the fall-back, labelled with its source and the phone's estimate (the network name wins a tie). While following (Track now,
Live), once GPS has answered in the last 30 s no other source is kept, so the track does not jump between sources.

**Android's "combined source"** on this build only picks between a GPS and a network position (`FusedLocationProvider` in frameworks/base: the newer by
more than 11 s, else the smaller claim). With no network source it is GPS passed on, and the companion says so. Accuracy is worded as the phone's estimate.

## Every search is reported
`locTry` in the sync: `{t, r: fresh|old|none, mode, why: timeout|off|permission|no_source|error, secs, prov, acc, taken, seen, used, src}`; `seen` and `used`
are satellites; `src` and `state.locSources` say whether GPS, network and the combined source are on, off or absent. The companion keeps the newest 20
(`hub/location-tries.js`). The words are in `page/location-text.js`. Both lists wait on the phone until a sync is answered.
A position is `[taken, lat, lon, accuracy, source, mode, kept]`; the companion and Home Assistant use the first six. The phone's sending goes by `kept`,
because an old position can be kept after newer ones were sent.

**Wi-Fi scans (app 0.7.3).** The network source needs a recent scan; Android throttles microG's background scans to about one per 30 minutes, so Phone
Guard requests one at each search and every 30 s while following (`LocationReporter.freshScan`).

## What makes it arrive (each of these failed once)
1. **Its own timer number.** The reports and the companion check-in both used PendingIntent number 3 on `AlarmReceiver`, so each replaced the other:
   `TimerIdGuardTest` now refuses a shared number. This, not only the restart fault fixed in 0.6.5, is why reports stopped.
2. **An exact timer.** An inexact one was held back 37 minutes in a forced deep sleep.
3. **Radios up for as long as the job takes** (`core/CheckWindow.kt`): the search plus 45 s, then 150 s for sending.
4. **Wi-Fi left on while resting** in a mode that reports ([radios-per-mode.md](radios-per-mode.md)): in deep sleep it could not reconnect once off.
5. A wake lock for the search and sending; the broadcast is let go at once (it would not last a 90 s search).
6. Updates and restarts set the timer up again (`core/LocationPlan.kt`).

## Track now (app 0.6.11, companion 0.12.0)
Agreed 2026-11-30: a parent asks for 5 to 60 minutes (extend or stop; three hours at most in all). It works with the mode's Location off. At first the phone showed
nothing; from app 0.6.12 (owner, 2026-11-30) a location symbol is in the top bar of Phone Guard's screens while it runs, as it is for Live reports and
while Navigate is open. It is not drawn over other apps or on a mode's ordinary Android home. (The UK Children's Code, standard 11, asks for an obvious
sign where it applies: look again before offering this to others.) No extra check-ins: the request goes with the next one and lapses after an hour. The phone starts the clock when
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

## Map services the companion asks for a phone
OpenStreetMap map pictures, Overpass and Nominatim place searches, Transitous journeys and postcodes.io all get `User-Agent:
PhoneGuardCompanion/<version> (+https://github.com/durkimat/phoneguard)` (`src/outside.js`; the owner agreed on 2026-11-30). Rules read that day:
OpenStreetMap's tile policy wants a contactable name and pictures kept at least a week (the phone now keeps its own copies for a week,
`core/TileKeep.kt`; Cloudflare's page does not say whether its cache works on a workers.dev address); Nominatim wants an identifying name and at most
one request a second, with results cached; Transitous wants name, version and a contact, is for non-commercial open-source use only, and asks to be
told before more than 720 journey plans a day.

## Testing it
Pair an emulator with a local companion (a temporary debug-only build: plain HTTP to 10.0.2.2 and a command that calls `WorkerLink.start`; do not commit).
`dumpsys battery unplug`, screen off, `dumpsys deviceidle force-idle`. To end forced sleep use `dumpsys battery reset`, wake, then
`dumpsys deviceidle disable all` and `enable all`. Silent or rough sources: `appops set com.android.shell android:mock_location allow`, then
`su 2000 cmd location providers add-test-provider gps` (and `network`, `fused`), `set-test-provider-enabled`, `set-test-provider-location ... --accuracy 800`.
Watch several reporting cycles, not one: the shared-number fault let the first report through.
