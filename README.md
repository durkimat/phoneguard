# Phone Guard

**A first phone that calls, texts and helps them get about, without taking over their life.**

**[See what it does and what it looks like](docs/features.md)**

Phone Guard turns the Qin J36, a small Android phone with real keys, into a child's phone that you manage from your own phone. At school or work it can be a plain old-style phone; the rest of the time it can do more, still driven from the keypad. No Google account is needed on the phone, and this project runs no service for you: your settings live in a small private "companion" in **your own free Cloudflare account**.

> **Status: working prototype.** It runs on one phone model, which has to be unlocked and flashed. Flashing can go wrong and voids any warranty. Not every part has had long use on a real phone.

## What it does

- **Modes on a timetable** (for example Day, School/work and Night): which apps appear, whether the touchscreen and pull-down shade work, a grey screen, sound, calls, WhatsApp, radio, battery saving and location.
- **Its own keypad screens** for calls, texts, contacts, WhatsApp, email, calendar, clock, weather, walking and public transport directions (Britain), music and internet radio, camera, gallery and games, in several themes.
- **A parent page** for the timetable, quick changes, app approval, screen time, battery, mobile data, location and updates.

## Getting started

1. **Put Phone Guard on the phone:** [getting started](docs/getting-started.md) (Windows, macOS or Linux). It erases the phone. See the note below about the image.
2. **Create your companion and pair the phone:** [family setup guide](docs/family-setup.md). Allow about half an hour; you need a computer with Node.js and a free Cloudflare account.
3. **Day to day:** [using the phone](docs/day-to-day.md), [signing in to the parent page](docs/sign-in.md), [updating](docs/updating.md), and [system updates](docs/system-updates.md) for the phone's whole system.

### The phone image: experimental

The installer downloads the newest published image: a GitHub release whose tag starts with `image-`. This image is **experimental**. The same system has been tested by updating a Qin J36 that already had it, but it has not yet been installed from scratch on a phone, and the step that empties a stock phone's large `product` partition has only been tested against a simulated phone. Installing erases the phone and can go wrong, so make the backup and read [troubleshooting](docs/install/troubleshooting.md) before you start. You can also [build the image yourself](docs/build-it-yourself.md); that takes a Linux machine with about 300 GB of free disk and several hours.

## Privacy, in short

- The companion is yours. Passwords for connected services are locked in your browser so that only the child's phone can unlock them.
- Some features have to ask outside services for what they need, for example weather, maps and journeys, music and cover art, voice typing, and location. The guides for each feature say what is sent.
- **WhatsApp** uses an unofficial connection that WhatsApp's terms do not allow, so the linked account could be limited or banned. It is optional.

## Known limits

- The setup tool runs from source with Node.js; there is no packaged download yet.
- Connecting Cloudflare uses a key you create from a link, not yet a "Sign in" button.
- Keep your private parent link somewhere safe. If you lose it and have no browser still signed in or passkey set up, there is no way back in other than setting up again.
- Changes reach the phone at its next check-in: within about a minute while it is in use, otherwise about every 15 minutes.

## Also in this repository

- **Family Chat**, a separate app that lets a child use parent-chosen WhatsApp groups on an ordinary Android phone (test builds): [read this first](docs/familychat-README.md).

| Folder | Contents |
|---|---|
| `controller/` | the Android apps: Phone Guard, Family Chat and shared parts |
| `companion/` | the Cloudflare companion and the setup tool |
| `build/` | the recipe for the phone's system image |
| `installer/` | the script that checks, backs up and flashes a phone |
| `rig/` | emulator and test scripts |
| `docs/` | guides and design notes |

Design history is in [SPEC.md](SPEC.md) and [BACKLOG.md](BACKLOG.md); developers can start with the [companion developer notes](docs/companion-developers.md).

## Licence

Phone Guard's own code is [Apache-2.0](LICENSE). The phone image also contains other projects' and the manufacturer's files under their own terms: see [licensing](docs/licensing.md) and [NOTICE.txt](NOTICE.txt).
