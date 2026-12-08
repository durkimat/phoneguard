# Research: syncing contacts, calendar and tasks; a simple browser (8 December 2026)

Web research only; nothing was installed or tried on a phone. See BACKLOG.md.

## Sync
What Phone Guard has: Calendar reads and edits Android's calendar store, plus read-only calendar links sent by the companion. Contacts reads Android's contact
store (no add or edit found in Phone Guard's own screens). No tasks.

- **DAVx5** (GPLv3, free from F-Droid, https://f-droid.org/en/packages/at.bitfire.davdroid/): two-way contacts (CardDAV), calendars (CalDAV) and tasks. Fills
  Android's own stores, so our screens would show the results. Must be exempt from battery saving; syncs at 15 minutes or longer
  (https://manual.davx5.com/settings.html).
- Google works only through Google's own sign-in (https://www.davx5.com/tested-with/google/); neither Google nor DAVx5 supports it officially, and Google Tasks
  is not available. Whether that sign-in works without Google Play services is **unverified**.
- Tasks need a companion app: jtx Board or Tasks.org (https://manual.davx5.com/tasks_notes.html). We have no tasks screen.
- Pre-filling an account from the parent side: DAVx5 documents a setup link and managed settings (https://manual.davx5.com/integration.html); unverified.
- EteSync needs its own server. DecSync looks dormant. ICSx5 is read-only subscriptions, which we already have.

## Browser
- **EinkBro** (https://github.com/plateaukao/einkbro, GPL-3 per F-Droid): D-pad support is an option, volume keys can page; no greyscale setting; no
  allow-list or kiosk mode found, so a child could browse anywhere.
- **TV Bro** (https://github.com/truefedex/tv-bro): made for remote controls; no allow-list found; has downloads.
- **Own small viewer** on the system WebView: allow-list, no address bar, no downloads, D-pad moves a pointer or between links, number keys for saved pages,
  greyscale by a colour filter. How well Android 14's WebView moves between links with a D-pad is **unverified**: test first.
