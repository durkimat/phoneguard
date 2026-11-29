"""Turns a child's timetable into the config the controller enforces (see controller Config.kt)."""
from __future__ import annotations

import copy
import hashlib
import json
from datetime import date, datetime, time, timedelta
from zoneinfo import ZoneInfo

WINDOW_DAYS = 14


# What a mode does when the parent has not chosen: School is locked down like a classic Nokia, the rest is open.
LOCKDOWN_KEYS = ("launcher", "touch", "shade", "kiosk", "sound", "inbound", "wa", "wa_app", "camera", "location", "loc_every", "notes", "idle_min", "screen_off_min", "radio", "radios_sleep")
# notifications per mode: listed on the Nokia screens (show) or cleared as they arrive (off)
NOTE_MODES = ("show", "off")
# position reporting per mode: off (also switches the phone's location off), low accuracy (network) or GPS; minutes between reports, 0 is live
LOC_MODES = ("off", "network", "gps")
SOUNDS = ("normal", "vibrate", "silent")
# how WhatsApp may check for messages in a mode: never, only when opened, or briefly every 30 or 60 minutes
WA_CHECKS = ("off", "open", "30", "60")
# which WhatsApp the phone's menus use: the real app when it is installed and allowed (auto), our simple screens, or the real app
WA_APPS = ("auto", "simple", "full")
# internet radio per mode: not offered, only the parent's list of stations, or any station (browse and find)
RADIO_MODES = ("off", "presets", "any")
CLOCK = "com.android.deskclock"
# apps the power saver never closes unless a parent changes the list: they must be ready to ring, deliver or sync in the background
DEFAULT_KEEP_RUNNING = ["com.android.deskclock", "com.dumbermini.davx", "com.whatsapp"]


def lockdown_defaults(mode_id: str) -> dict:
    if mode_id == "school":
        return {"launcher": "nokia", "touch": False, "shade": False, "kiosk": True, "sound": "silent", "inbound": False, "wa": "open", "wa_app": "simple", "camera": True, "location": "off", "loc_every": 30, "notes": "off", "idle_min": 10, "screen_off_min": 5, "radio": "any", "radios_sleep": True}
    # the Nokia screens are the home screen in every mode; only School also turns touch off and locks the phone to its apps
    return {"launcher": "nokia", "touch": True, "shade": True, "kiosk": False, "sound": "normal", "inbound": True, "wa": "30", "wa_app": "auto", "camera": True, "location": "off", "loc_every": 30, "notes": "show", "idle_min": 10, "screen_off_min": 5, "radio": "any", "radios_sleep": True}


def mode_with_defaults(mode_id: str, mode: dict) -> dict:
    """A mode with every lockdown setting filled in (older data has none of them)."""
    out = dict(mode)
    for k, v in lockdown_defaults(mode_id).items():
        out.setdefault(k, v)
    return out


def whatsapp_defaults() -> dict:
    """Nobody is allowed until a parent chooses: everyone, or a list of numbers and "g:Group name" entries."""
    return {"all": False, "allowed": [], "perMinute": 5, "perDay": 200}


def whatsapp_with_defaults(child: dict) -> dict:
    w = whatsapp_defaults()
    w.update(child.get("whatsapp") or {})
    return w


def default_child(name: str) -> dict:
    week = {}
    for dow in range(1, 8):
        segs = [[0, 420, "night"]]
        if dow <= 5:
            segs.append([510, 930, "school"])
        segs.append([1260, 1440, "night"])
        week[str(dow)] = segs
    return {
        "name": name,
        "tz": "Europe/London",
        "base": "day",
        "notify": "",  # e.g. notify.mobile_app_dumbphone2, used for the sync-now nudge
        "modes": {
            "day": {"name": "Day", "allowAll": True, "allow": [], "gray": False, **lockdown_defaults("day")},
            # School leaves the Clock out so no alarm can ring; Night keeps it so the morning alarm works
            "school": {"name": "School", "allowAll": False, "allow": [], "gray": True, **lockdown_defaults("school")},
            "night": {"name": "Night", "allowAll": False, "allow": [CLOCK], "gray": False, **lockdown_defaults("night")},
        },
        "override": None,  # a mode id to force, or None for the timetable
        "week": week,
        "holiday": None,  # {"from": "2026-12-19", "until": "2027-01-04"}
        "protect_extra": [],
        "unprotect": [CLOCK],  # a mode can hide the Clock
        "restrictions": None,
        "whatsapp": whatsapp_defaults(),
        "location": None,  # {"lat": 51.75, "lon": -0.34} for the weather on the phone; None means no weather
        "notes_hide": [],  # apps whose notifications are cleared as they arrive, besides the built-in noise list
        "pinned": [],  # apps shown in the Nokia main menu itself; the other allowed apps are under "Android Apps"
        "known": None,  # packages the parent has already seen; None until the first sync
    }


def _local_ms(tz: ZoneInfo, d: date, minutes: int) -> int:
    if minutes >= 1440:
        dt = datetime.combine(d + timedelta(days=1), time(0, 0), tzinfo=tz)
    else:
        dt = datetime.combine(d, time(minutes // 60, minutes % 60), tzinfo=tz)
    return int(dt.timestamp() * 1000)


def _in_holiday(child: dict, d: date) -> bool:
    h = child.get("holiday")
    if not h:
        return False
    try:
        return date.fromisoformat(h["from"]) <= d <= date.fromisoformat(h["until"])
    except (KeyError, ValueError):
        return False


def build_config(child: dict, now_ms: int, options: dict | None = None) -> dict:
    tz = ZoneInfo(child["tz"])
    today = datetime.fromtimestamp(now_ms / 1000, tz).date()
    segments = []
    for i in range(WINDOW_DAYS):
        d = today + timedelta(days=i)
        for start, end, mode in child["week"].get(str(d.isoweekday()), []):
            if mode == "school" and _in_holiday(child, d):
                mode = "day"
            segments.append({"from": _local_ms(tz, d, start), "to": _local_ms(tz, d, end), "mode": mode})
    modes = {}
    for mid, m0 in child["modes"].items():
        m = mode_with_defaults(mid, m0)
        modes[mid] = {"name": m.get("name", mid), "allowAll": bool(m.get("allowAll")),
                      "allow": sorted(set(m.get("allow", []))), "gray": bool(m.get("gray")),
                      "launcher": "nokia" if m["launcher"] == "nokia" else "default",
                      "touch": bool(m["touch"]), "shade": bool(m["shade"]), "kiosk": bool(m["kiosk"]),
                      "sound": m["sound"] if m["sound"] in SOUNDS else "normal", "inbound": bool(m["inbound"]),
                      "wa": m["wa"] if m["wa"] in WA_CHECKS else "open",
                      "waApp": m["wa_app"] if m["wa_app"] in WA_APPS else "auto",
                      "camera": bool(m["camera"]),
                      "radio": m["radio"] if m["radio"] in RADIO_MODES else "any",
                      "radiosSleep": bool(m["radios_sleep"]),
                      "location": m["location"] if m["location"] in LOC_MODES else "off", "locEvery": max(0, int(m["loc_every"])),
                      "notes": m["notes"] if m["notes"] in NOTE_MODES else "show",
                      "idleMin": max(0, min(int(m["idle_min"]), 1440)),
                      "screenOffMin": max(0, min(int(m["screen_off_min"]), 1440))}
    cfg = {
        "base": child.get("base", "day"),
        "modes": modes,
        "segments": segments,
        "windowEnd": _local_ms(tz, today + timedelta(days=WINDOW_DAYS - 1), 1440),
        "pattern": {"tz": child["tz"], "days": copy.deepcopy(child["week"])},
        "protectExtra": sorted(child.get("protect_extra", [])),
        "unprotect": sorted(child.get("unprotect", [])),
    }
    if child.get("restrictions") is not None:
        cfg["restrictions"] = sorted(child["restrictions"])
    w = whatsapp_with_defaults(child)
    cfg["whatsapp"] = {"all": bool(w["all"]), "allowed": [str(x).strip() for x in w["allowed"] if str(x).strip()],
                       "perMinute": int(w["perMinute"]), "perDay": int(w["perDay"])}
    loc = child.get("location")
    if loc:
        cfg["location"] = {"lat": round(float(loc["lat"]), 3), "lon": round(float(loc["lon"]), 3)}
    if options and options.get("spotify_client_id"):  # public by design (no secret), set once for all phones in the integration's options
        cfg["spotifyClientId"] = options["spotify_client_id"]
    if child.get("spotify_refresh"):  # signed in from HA: the phone takes this refresh token (it holds no password and no client secret)
        cfg["spotifyRefresh"] = child["spotify_refresh"]
    cmds = [c for c in child.get("commands", []) if isinstance(c, dict)]
    if cmds:  # installs, updates and removals waiting for the phone to do (each leaves this list once the phone reports back)
        cfg["appCommands"] = [{k: c.get(k, "") for k in ("id", "kind", "pkg", "name", "url", "sha256")} | {"size": int(c.get("size", 0))} for c in cmds]
    stations = [{"name": str(x.get("name", "")).strip()[:40], "url": str(x.get("url", "")).strip()} for x in child.get("radio_stations", []) if isinstance(x, dict)]
    stations = [x for x in stations if x["name"] and x["url"].startswith("https://")]  # Android blocks plain http streams
    if stations:  # the parent's list; without one the phone uses the stations it was built with
        cfg["radioStations"] = stations
    if child.get("idle_dry_run"):
        cfg["idleDryRun"] = True
    cfg["keepRunning"] = sorted(str(x) for x in child.get("keep_running", DEFAULT_KEEP_RUNNING))
    cfg["notesHide"] = sorted(str(x) for x in child.get("notes_hide", []))
    cfg["pinned"] = [str(x) for x in child.get("pinned", [])]
    look = {LOOK_KEYS[k]: v for k, v in (child.get("look") or {}).items() if k in LOOK_KEYS and v}
    if look:  # what the parent chose for how the phone looks; anything left out is the phone's own choice
        cfg["look"] = look
    if child.get("override") in modes:
        cfg["override"] = child["override"]
    digest = hashlib.sha1(json.dumps(cfg, sort_keys=True).encode()).hexdigest()[:12]
    cfg["version"] = int(digest, 16)
    return cfg


# The phone's look: what a parent may choose (the ids are the phone's own: Themes, Fonts and MenuStyles in the launcher).
LOOK_THEMES = ("green", "grey", "amber", "orange", "mac", "macdark", "calm")
LOOK_FONTS = ("mono", "sans", "vt323", "pixelify", "inst", "inter", "silk", "dot", "j15", "j10", "tiny", "micro", "hand", "doto", "bit", "ps2p", "bench", "jac", "sixty")
LOOK_MENUS = ("list", "grid", "text")
LOOK_OPTS = {
    "windows": ("stripes", "platinum", "flat"),
    "colour": ("mono", "red", "colour"),
    "wall": ("dither", "plain", "blue", "green"),
    "shadow": ("on", "off"),
    "bars": ("red", "same", "grad", "none"),
}
LOOK_KEYS = {
    "theme": "theme", "font": "font", "menu_style": "menuStyle", "accent": "accent",
    "windows": "windows", "colour": "colour", "wall": "wall", "shadow": "shadow", "bars": "bars",
    "font_display": "fontDisplay", "font_text": "fontText", "font_label": "fontLabel",
}


def clean_look(v) -> dict | None:
    """Check a look the parent chose. Empty or missing entries mean "leave it to the phone"; nothing at all means no look (None)."""
    if v is None:
        return None
    if not isinstance(v, dict):
        raise ValueError("look must be an object")
    out: dict = {}
    for k, val in v.items():
        if k not in LOOK_KEYS:
            raise ValueError(f"look has no setting {k!r}")
        if val in (None, ""):
            continue
        ok = {"theme": LOOK_THEMES, "font": LOOK_FONTS, "menu_style": LOOK_MENUS, "font_display": LOOK_FONTS, "font_text": LOOK_FONTS, "font_label": LOOK_FONTS, **LOOK_OPTS}.get(k)
        if ok is not None and val not in ok:
            raise ValueError(f"look {k} {val!r} is not one of {', '.join(ok)}")
        if k == "accent" and not (isinstance(val, str) and len(val) == 7 and val[0] == "#" and all(ch in "0123456789abcdefABCDEF" for ch in val[1:])):
            raise ValueError("look accent must be a colour like #D42A1E")
        out[k] = val
    return out or None


def cfg_hash(cfg: dict) -> str:
    return f"{cfg['version']:012x}"


def resolve_mode(cfg: dict, boost: dict | None, now_ms: int) -> str:
    """Mirror of the controller's Engine.scheduledMode, for display only."""
    if cfg.get("override") in cfg["modes"]:
        return cfg["override"]
    for s in cfg["segments"]:
        if s["from"] <= now_ms < s["to"]:
            return s["mode"]
    if now_ms >= cfg["windowEnd"] and cfg.get("pattern"):
        p = cfg["pattern"]
        z = datetime.fromtimestamp(now_ms / 1000, ZoneInfo(p["tz"]))
        minute = z.hour * 60 + z.minute
        for start, end, mode in p["days"].get(str(z.isoweekday()), []):
            if start <= minute < end:
                return mode
    return cfg["base"]
