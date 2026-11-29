# How a phone checks in with the companion

## Ordinary check-in (unchanged)
About every 15 minutes, and after events (an update's progress, a location report, a WhatsApp check). It uploads what the phone has to report and brings back
the settings. While radios rest it opens a window for them.

## Quick check while in use (app 0.6.0, companion 0.9.0; built 2026-11-29, not yet released or tried on a phone)
While the screen is on and unlocked, the phone asks `POST /api/check` **about every 60 seconds**, and once just after unlocking. The question carries the
companion's **change number** from the last check-in; the answer says whether it has moved. Only then does the phone check in fully. The number goes up
after any successful change a parent makes (`family.js`, `bumpRev`). `core/CheckPlan.kt`, `companion/FastCheck.kt`.

**Why not simply check in fully every minute:** a full check-in uploads the app list, usage and logs, adds a line to the battery diary, and has the Worker
unpack and rewrite the phone's whole history (hundreds of kilobytes after two weeks).

**What was considered**
- *Cloudflare free plan* (Cloudflare's pricing and limits pages, read 2026-11-29): 100,000 Worker requests and 100,000 Durable Object requests a day,
  5 million rows read and 100,000 rows written a day, 13,000 GB-s of Durable Object time; over a limit, requests of that kind fail until 00:00 UTC.
  A quick check is one request of each, reads a few rows and **writes none**. A phone in use for 3 hours makes about 180 a day, one used for 16 hours
  about 960: four such phones use under 4% of the request allowance. The pages differ on the processor-time limit for a Durable Object on the free
  plan; a check does one signature check and one signature, less than a full check-in does.
- *Mobile data*: **estimated**, not measured, at 1.5 KB a check on a reused connection and up to about 6 KB when a new one must be made:
  3 hours of use a day is roughly 8 to 32 MB a month.
- *Battery*: no alarm and no wake lock; the timer stops when the screen goes off, so radios rest as before.
- *Replay*: the check uses up no signature counter (that would mean a write each time). A copied question can only learn whether something changed,
  and each answer is signed and tied to its question.
- *Failure*: waits double after each failure, up to 15 minutes. With an older companion (no change number) the phone does not ask at all.
- *What it does not speed up*: changes that come from time passing (the timetable, a boost ending) were already worked out on the phone. A phone that is
  locked still hears at its next ordinary check-in.
- *An update asked for by the parent* now starts within about a minute if the phone is in use, so the app may restart while being used.

## The parent page
It shows "in use now" while quick checks are arriving (kept in memory only), and looks for a newer release by itself when opened, so the
**Check for updates** button is gone. The phone's About screen keeps "Check now": it is still the way to see, on the phone, why a check-in fails.
