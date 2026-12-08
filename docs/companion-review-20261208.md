# Parent page review and Home Assistant plan (8 December 2026): proposal, not yet agreed

## What is wrong now
- A screen of status tiles before the tabs; most sections open and long (Timetable about 6 phone screens).
- Apps are configured in many places: mode matrix, three more app lists under "Apps on the Nokia menu" (menu, notifications, never close), overnight
  updates' own list, app store, removals in Core software, WhatsApp and Spotify installs under Services, "allow new apps" under Mode settings.
- Mode settings is a 25-row table that scrolls sideways on a phone, showing one mode at a time anyway.
- Related things apart: two notification settings, two clock settings, alarms in two places, holiday away from the timetable.
- Services show every form whether or not the service is used. Family-wide switches sit inside one phone's sections.

## Proposed structure
- Header: one status line (mode, battery, last seen, location).
- **Now**: mode, boost, location; screen time and battery folded.
- **Rules**: pick a mode, then its settings in groups; the week as coloured bars, edit one day at a time; holiday here; "Tamper protection" folded
  (recommended set, customise).
- **Apps**: one list, one row per app; tap it for modes, main menu, notifications, keep running, overnight update, remove. New apps at the top.
  One "Add apps" place (app store, WhatsApp, Spotify).
- **Services**: a card per service with its state and Set up / Edit (WhatsApp, Email, Calendars, Music with radio stations, Weather).
- **Phone**: Core software, Appearance (theme and accent; the rest under Advanced), Lock, Manage.
- **Family page**: account and family-wide switches together.
- Candidates to remove: the power saver's "only report" switch, unused view fields (`notify`, `update`, `image_apps`), old check-in path.

## Home Assistant
- Tokens made on the parent page: named, shown once, stored hashed, revocable, last used; scope "read" or "read and control". Never secrets or PIN.
- A small versioned API for integrations (`/api/ha/v1`), separate from the page's `view` so page changes cannot break it and sensitive data
  (messages settings, mail servers, app inventory) is left out by construction. Log what a token did.
- HA integration: a device per phone with location tracker, sensors (mode, battery, last seen, screen time, updates), mode select, boost and locate
  buttons, update entity. Full configuration stays on the companion page, linked from HA.
- To fix first: the only credential today is the all-powerful parent key; some reads write to storage; two writers can overwrite each other
  (whole-timetable and whole-mode saves); a removed passkey leaves its sessions signed in.

## Order
Apps tab, then Rules, then Services and Phone, then tokens and API, then the HA integration.
