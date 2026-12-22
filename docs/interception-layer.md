# A layer between apps and Android (noted 2026-12-22)

Status: **not planned.** The owner asked whether such a layer is possible. Keep this as a technique to try if we hit a
problem or need to add something the current approach cannot do. Nothing below marked "untried" has been tested.

## The idea
We build the system image, so the layer between apps and Android is ours to patch. Apps often carry their own UI
toolkit and draw their own pixels (games, web pages, newer-style apps), so this layer controls **windows, keys, size
and colour** reliably, but what is **inside** an app only patchily.

## Options (untried)
| Technique | Could do | Limits |
|---|---|---|
| Per-app keypad maps (system patch) | Soft keys and number keys act inside touch-only apps | A map per app; app updates can break it |
| Per-app display settings | Text size, density, scale per app for the small screen | Some apps lay out badly. Scaling can be tried over adb first |
| Theme overlays (RRO) | Our colours, fonts, shapes on Android's screens and some apps | Apps with their own styling ignore most of it |
| App inside our frame (trusted virtual display) | Our title and soft-key bar around another app | Biggest job. An untrusted display was refused for Spotify (BACKLOG, 2026-11); a system patch might allow it |
| Patch the UI classes apps load | Restyle or intercept standard buttons, lists, dialogs everywhere | Misses self-drawn UI, upkeep on each Android update, can stop boot |

## Already in use, could go further
- Accessibility service: reads another app's screen and presses its buttons; our screen can stand over it (fragile).
  See docs/workarounds.md.
- Using an app's data or controls (notifications, media session) and drawing our own UI: preferred where possible.

## Decided against
Hooking other apps' code (Xposed and the like): hard to maintain, apps may refuse to run, weakens a child's phone.

## If we pick this up
Start with per-app keypad maps plus per-app scaling, on one troublesome app, on the emulator. A proper version of
either needs a new system image.
