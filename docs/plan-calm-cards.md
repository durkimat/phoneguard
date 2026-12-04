# Calm cards: the modern theme and the changes agreed with it

Owner's go-ahead: 2026-11-29. The look to build is the browser prototype, `docs/design/calm-cards-prototype.html` (open in a browser).

## How we work (owner, 2026-11-29)
The J36 is a development phone with no live users: push on, release, and fix forward. **The owner will say when it comes into real use**; releases and changes
then need more caution. Publishing releases and updating the live companion are authorised for this work. The owner cannot test for now, so every release
note must say what has not been checked on the phone.

## Decisions
- **Themes** are chosen on the phone; the parent can enforce one from the companion.
- **Calm cards:** wallpaper-led Home; "glass" boxes (one picture made once per wallpaper: a light tint everywhere, more only where a pixel would take text
  under 4.5 : 1), kept as a style even where not needed; pale pictures get pale boxes and dark text; menu words only on glass.
- **Menu styles**, a setting of the theme: peek cards, list with preview, cross menu.
- **Transitions:** slide and block fade (blocks 32 px, 560 ms); Back is the reverse. Motion: Full, Reduced, Off. A key never waits for movement.
- **Now Playing:** the wallpaper background, glass panel, cover unaltered. (The owner knows Spotify's design guidance asks for a colour from the artwork; a
  version meant for marketing would need that and the rest of Spotify's rules looked at again.)
- **Highlight colour:** a few from the wallpaper, one chosen automatically. **Wallpapers:** our own calm pictures and the child's photos; a parent may force a
  plain background in a mode.
- **Other screens:** the new colours, fonts and glass on their present layouts first; redesign later where wanted.
- **Artwork:** Spotify's covers, radio station logos, and an open song-cover lookup (MusicBrainz and the Cover Art Archive) for radio, perhaps Spotify later.
- **Parent controls:** the theme (enforced if wished) and wallpaper by mode. Menu style and motion stay with the phone's user.

## Decisions that apply to every theme, Nokia included
- The D-pad moves; OK selects; the two keys under the screen do what their labels say, and the labels carry **no sideways arrows**.
- In lists and menus **D-pad right opens and left goes back** (the reverse of 0.5.5). Where sideways already means movement (grid, cards, text, games,
  music, values in a form) it keeps that meaning.
- Nokia **Home**: D-pad left and right no longer repeat the keys under the screen.
- **Keys help:** hints leave the screens; "Options > Keys help" where there is an Options menu, a held key elsewhere (chosen after checking for clashes).
- **Pop-ups:** notice, message, question (safe answer first), picker. The **emoji box** is a half-screen picker: OK adds and it stays open, left key deletes,
  `*` and `#` change group, right key closes.
- **Narrower Nokia icon grid** (tiles 3 px narrower each side) and the layout rules that go with it: text and icons stay between x 12 and 468; bars,
  highlights, backgrounds and scrolling rows may reach the edges. Notification badges stay as they are. Content positions are shared between themes.

## Faster check-ins while the phone is in use
See `docs/check-in.md`.

## Stages (built and checked one at a time, released together: owner, 2026-11-29)
1. Faster check-ins; the companion looks for new releases by itself.
2. Every theme: the key rules, labels without arrows, keys help, narrower grid.
3. Pop-ups and the emoji box.
4. Calm cards core: theme choice and parent enforcement, wallpaper and glass, Home, the three menus, lists, transitions, Now Playing, and a crash fallback to Nokia.
5. Calm cards on the remaining screens.
6. Artwork: covers, station logos, open song lookup.

Update the status here as stages land.

**2026-11-29: stages 1 to 4 built and tried in the emulator** (not on the J36). How calm cards is put together: it is a `Chrome` over the same painted
screens as Nokia and Mac (`calm/CalmChrome.kt`), so positions are shared and every screen takes on its colours; the picture work is plain Kotlin
(`calm/Glass.kt`, `CalmPlan.kt`, tested for 4.5 : 1 on every pixel of the glass); transitions replay recorded frames (`CalmMotion.kt`). If it fails while
drawing, or the app crashes or hangs in three starts in a row before 30 seconds are up (from 0.6.16; before that any three cut-short starts counted), the phone shows Nokia until the theme is chosen again or the app is updated (`CalmGuard.kt`).
The parent enforces it through "Look of the phone", and "Plain wallpaper" is a per-mode setting in the companion (the Home Assistant hub has the theme
in its lists but not the per-mode setting).
Stage 5: the gallery, stickers, camera, calls, ringing alarms, the power menu, the lock cover and volume bar all take the wallpaper's colours
(`calm/CalmColours.kt`, `launcher/OverlaySkins.kt`). Layouts are the same as in the other themes. A call or alarm that calm cards fails to draw is
redrawn in Nokia.
Stage 6: Now playing shows a picture in every theme. Spotify: Spotify's own cover, never recoloured or covered. Radio: the song's cover (MusicBrainz,
then the Cover Art Archive), else the station's logo (radio-browser.info), else an icon; in Nokia and mono Mac, radio pictures are drawn in the
theme's two colours. Rules in `music/ArtRules.kt`, fetching and keeping in `music/ArtLoader.kt` (only while Now playing is on screen; one search a
second at most; "none" remembered for a week; a busy server retried later). **What leaves the phone:** the artist and song to musicbrainz.org, picture
requests to coverartarchive.org (served from archive.org) and the logo's host, and the stream's address and station name to radio-browser.info.
Requests name only a generic client, except the MusicBrainz search, which also gives the project's GitHub page as the contact MusicBrainz asks for
(owner's choice, 2026-11-29; it includes the owner's username). The radio station directory's old User-Agent no longer carries that address (0.6.1).
The lookup was checked from the build machine on 2026-11-29 (it answered "busy" some of the time); the emulator has no internet, so the pictures were
checked on screen with made-up ones.

## J36 checklist (not yet tried on the phone)
See the release note for 0.6.0; record results in `docs/owner-test-list.md` or here.

## After the owner's first test on the J36 (2026-11-29, released as 0.6.2)
- Transitions move only the content: the status line, the two key labels and the wallpaper stay still (owner agreed).
- Home's boxes: one width (12 to 468) and one gap (`calm/HomeCards.kt`); the selection outline is the box. In every theme the clock's selection box
  is as wide as the others and takes in the alarm line and date.
- Menu styles apply to the main menu **and the menus behind it** (Settings and its pages, Extras, Messages, Phone options, Clock, Games, Music).
  Lists of things (contacts, messages, stations, forms, option menus) stay lists. A fourth style, **Simple list**.
- The cross menu lists the places themselves under Talk, Media, Day, Extras and Phone, as the prototype did (0.6.0 wrongly listed only the main menu's
  own entries).
- The analyser lies over the foot of the picture, partly see-through (0.6.0 hid the picture while it was on). **Cover art: Card or Large** (Appearance);
  large fills the space behind the lower panel. Station logos are always shown as a card. The analyser and panel over Spotify's covers are against
  Spotify's design guidance; the owner has accepted that for this personal project.

