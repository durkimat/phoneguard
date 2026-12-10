# The sync schedule

One timer on the phone (`SyncClock`) for check-in, position, calendar links, email and WhatsApp. Each mode has a cycle (5 minutes to 4 hours) and each job takes every 1st, 2nd, 4th, 8th or 16th turn, only on "Check now", or not at all. Wake-ups fall on the same clock grid, so the radios come up once.

- The parent sets it in the mode's **Sync** section. The companion stores turns (`sync_every`, `sync_loc`, `sync_cal`, `sync_mail`, `sync_wa`) and sends the phone minutes (`syncEvery`, `calEvery`, `mailEvery`, `waEvery`, `locEvery`, `locManual`).
- Until a parent sets it, nothing new is sent and the phone derives it from the older settings; calendar and email default to hourly.
- Phone apps before 0.8.0 ignore the new fields and follow `wa` and `locEvery`; their check-in stays at 15 minutes.
- Not on the timer: calls and texts, Ring, messages and "Track now", live location, and the one-minute quick check while the phone is in use.
