package io.github.durkimat.phoneguard.core

import org.json.JSONArray
import org.json.JSONObject

/** One mode: which apps are visible and whether the screen is grey. Hiding is the only mechanism. */
data class ModeDef(
    val id: String,
    val name: String,
    val allowAll: Boolean,
    val allow: Set<String>,
    val gray: Boolean,
    /** "default" (the normal launcher) or "nokia" (our keypad launcher). */
    val launcher: String = "default",
    /** Whether the touchscreen works. Off swallows every touch. */
    val touch: Boolean = true,
    /** Whether the pull-down shade works. */
    val shade: Boolean = true,
    /** Lock the phone to the allowed apps: no recents, no power menu, no leaving the task. */
    val kiosk: Boolean = false,
    /** "normal", "vibrate" or "silent". Silent still lets starred contacts ring through. */
    val sound: String = "normal",
    /** Whether incoming calls are allowed. Off hangs up on every incoming call. */
    val inbound: Boolean = true,
    /** WhatsApp checks: "off", "open" (only when the owner opens WhatsApp), "30" or "60" (minutes between checks). */
    val wa: String = "open",
    /** Which WhatsApp the menus use: "auto" (the real app when it is installed and allowed), "simple" (our screens) or "full" (the real app). */
    val waApp: String = "auto",
    /** Whether our themed camera is offered in the menu in this mode. */
    val camera: Boolean = true,
    /** Voice typing (the microphone button in text fields) and voice commands, per mode; the parent page sets them (off in School/work by default). */
    val voiceTyping: Boolean = true,
    /** "Navigate" (places and journeys through the Worker) in this mode; the Worker refuses the lookups with where_off when it is false. */
    val whereTo: Boolean = true,
    val voiceCmds: Boolean = true,
    /** Position reporting: "off", "network" (low accuracy) or "gps". Off also switches the phone's location off. */
    val location: String = "off",
    /** Minutes between position reports; 0 means live (continuous). */
    val locEvery: Int = 30,
    /** The sync schedule (cycle, calendar, email, WhatsApp), see [SyncPlan]. */
    val sync: SyncPlan.Times = SyncPlan.Times(),
    /** Notifications: "show" lists them on the Nokia screens, "off" clears them as they arrive. */
    val notes: String = "show",
    /** Minutes an app may sit unused before it is closed in the background (0 = never). Music that is playing is never closed. */
    val idleMin: Int = 10,
    /** Minutes with the screen off before every app that is not protected, kept, playing or busy is stopped (0 = never). */
    val screenOffMin: Int = 5,
    /** Seconds the phone must be locked before the radios rest (when [radiosSleep] is on). Its own setting: [screenOffMin] is about closing apps. */
    val radiosAfterSec: Int = RADIOS_AFTER_SEC,
    /** Internet radio: "off", "presets" (only the parent's list of stations) or "any" (browse and find too). */
    val radio: String = "any",
    /** Playing the songs copied to the phone: "on" or "off". */
    val localMusic: String = "on",
    /** The music on servers at home (DLNA), within My music: "on" or "off". */
    val homeMusic: String = "on",
    /** Wi-Fi, Bluetooth and mobile data go off while the phone is locked and unused, and come back on for check-ins and when it is unlocked. */
    val radiosSleep: Boolean = true,
    /** Whether the mobile data left is shown on the home screen (when a plan is set on the phone). */
    val dataWidget: Boolean = true,
    /** Whether the home screen's Now strip (zone 5: music, then the next event) shows in this mode. */
    val nowStrip: Boolean = true,
    /** Whether alarms and the timer may ring in this mode (the parent page turns this off in School/work). Absent = on. */
    val alarms: Boolean = true,
    /** The parent asks for a plain wallpaper (calm cards) in this mode, whatever picture the phone has chosen. */
    val plainWall: Boolean = false,
)

/** How long a locked phone waits before its radios rest, when the parent has not chosen. */
const val RADIOS_AFTER_SEC = 60

/** One internet radio station: a name for the screens and an https stream address. */
data class RadioStation(val name: String, val url: String)

/** Who WhatsApp may read and write to, and how fast it may send. Set per device in HA. */
data class WaConfig(
    val all: Boolean = false,
    /** Phone numbers and "g:Group name" entries. */
    val allowed: List<String> = emptyList(),
    val perMinute: Int = 5,
    val perDay: Int = 200,
    /** "sim" (the official app on this phone is the account, we link to it) or "smartphone" (a linked device of the account on another phone). */
    val setup: String = "smartphone",
    /** "people", "group" (only the groups listed in [allowed], as "g:Name") or "all". */
    val who: String = "people",
    /** Put the child's name in front of what the phone sends ([tagName]), so the group can tell who wrote it. */
    val tagSent: Boolean = false,
    val tagName: String = "",
    /** The admin group (its id) this phone reads chat commands from; empty when none. Set by the companion, which holds it in the profile. */
    val adminGroup: String = "",
    /** Present only while the companion allows the WhatsApp setup window (SIM method). */
    val setupWindow: SetupAllow? = null,
)

/** Overnight updates (see [UpdatePlan]): [on], whether mobile [data] may be used, the quiet time in [atMin] minutes after local midnight, apps never updated. */
data class AutoUpdate(val on: Boolean = true, val data: Boolean = false, val atMin: Int = 180, val exclude: Set<String> = emptySet(), val lenMin: Int = 60)

/** The companion's side of the setup window: allowed until [allowedUntil], [extraMin] minutes added so far, [endRev] goes up when it says "End now". */
data class SetupAllow(val allowedUntil: Long, val extraMin: Int, val endRev: Int)

/** An absolute span of time with one mode. HA resolves holidays and timezones into these. */
data class Segment(val from: Long, val to: Long, val mode: String)

/** One slice of a repeating weekday pattern, in minutes after local midnight. */
data class PatSeg(val startMin: Int, val endMin: Int, val mode: String)

/** The same-weekday pattern used after the pushed window runs out. Days are ISO 1 (Mon) to 7 (Sun). */
data class Pattern(val tz: String, val days: Map<Int, List<PatSeg>>)

data class Config(
    val version: Long,
    val modes: Map<String, ModeDef>,
    val base: String,
    val segments: List<Segment>,
    val windowEnd: Long,
    val pattern: Pattern?,
    /** Packages a parent adds to the always-visible set. */
    val protectExtra: Set<String>,
    /** Default-protected-but-editable packages (clock, sync helper) the parent chooses to manage. */
    val unprotect: Set<String>,
    /** User restriction keys to enforce, or null for the built-in default set. */
    val restrictions: Set<String>?,
    /** A parent forcing one mode regardless of the timetable, until HA clears it. */
    val override: String? = null,
    val whatsapp: WaConfig? = null,
    /** Overnight app updates through the store. Absent = the defaults (on, Wi-Fi only, 03:00). */
    val autoUpdate: AutoUpdate? = null,
    /** Apps the parent put in the Nokia main menu itself; the other allowed apps go under "Android Apps". */
    val pinned: List<String> = emptyList(),
    /** The parent's radio stations in preset order; null means the phone's built-in list. */
    val radioStations: List<RadioStation>? = null,
    /** Where the weather is for (set from HA, the phone never asks for its own location). */
    val lat: Double? = null,
    val lon: Double? = null,
    /** Apps whose notifications are cleared as they arrive, besides the built-in list. */
    val notesHide: Set<String> = emptySet(),
    /** The Spotify developer app's Client ID (public, no secret), set once in HA; empty means Spotify is not set up. */
    val spotifyClientId: String = "",
    /** The key that makes this phone's wake texts (hex); empty when the parent has not switched waking by text on. */
    val wakeKey: String = "",
    /** The key and the modes for unlock codes typed on the phone (hex key); empty when the parent has not switched codes on. */
    val unlockKey: String = "",
    val unlockModes: List<String> = emptyList(),
    /** The contacts the parent keeps from the companion. */
    val contacts: List<ManagedContact> = emptyList(),
    /** The Spotify refresh token HA holds for this phone after a sign-in done in HA; empty when signed out there. */
    val spotifyRefresh: String = "",
    /** Apps the parent says must keep running in the background: never closed by the idle saver. */
    val keepRunning: Set<String>? = null,
    /** Report what the power saver would close without closing anything. */
    val idleDryRun: Boolean = false,
    /** Installs, updates and removals a parent asked for in HA, each once (the id says which have been done). */
    val appCommands: List<AppCmd> = emptyList(),
    /** Look settings a parent chose in HA (each optional); they win over the phone's own choice for that setting. */
    val look: ParentLook? = null,
    /** Alarm volume the parent chose (1 to 7), or 0 to leave it to the phone's own setting. */
    val alarmVolume: Int = 0,
    /** Whether the Clock app offers "Set time" (otherwise the time comes from the network only). */
    val timeLocal: Boolean = false,
) {
    companion object {
        private fun strings(a: JSONArray?): Set<String> {
            if (a == null) return emptySet()
            return (0 until a.length()).map { a.getString(it) }.toSet()
        }

        fun parse(text: String): Config {
            val o = JSONObject(text)
            val modes = mutableMapOf<String, ModeDef>()
            val mo = o.getJSONObject("modes")
            for (id in mo.keys()) {
                val m = mo.getJSONObject(id)
                modes[id] = ModeDef(
                    id = id,
                    name = m.optString("name", id),
                    allowAll = m.optBoolean("allowAll", false),
                    allow = strings(m.optJSONArray("allow")),
                    gray = m.optBoolean("gray", false),
                    launcher = m.optString("launcher", "default"),
                    touch = m.optBoolean("touch", true),
                    shade = m.optBoolean("shade", true),
                    kiosk = m.optBoolean("kiosk", false),
                    sound = m.optString("sound", "normal"),
                    inbound = m.optBoolean("inbound", true),
                    wa = m.optString("wa", "open"),
                    waApp = m.optString("waApp", "auto"),
                    camera = m.optBoolean("camera", true),
                    voiceTyping = m.optBoolean("voiceTyping", true),
                    whereTo = m.optBoolean("whereTo", true),
                    voiceCmds = m.optBoolean("voiceCmds", true),
                    location = m.optString("location", "off"),
                    locEvery = m.optInt("locEvery", 30),
                    sync = SyncPlan.Times(m.optInt("syncEvery", 0), m.optInt("calEvery", SyncPlan.UNSET), m.optInt("mailEvery", SyncPlan.UNSET), m.optInt("waEvery", SyncPlan.UNSET), m.optBoolean("locManual", false)),
                    notes = m.optString("notes", "show"),
                    idleMin = m.optInt("idleMin", 10),
                    screenOffMin = m.optInt("screenOffMin", 5),
                    radiosAfterSec = m.optInt("radiosAfterSec", RADIOS_AFTER_SEC).coerceIn(30, 3600),
                    radio = m.optString("radio", "any"),
                    localMusic = m.optString("localMusic", "on"),
                    homeMusic = m.optString("homeMusic", "on"),
                    radiosSleep = m.optBoolean("radiosSleep", true),
                    dataWidget = m.optBoolean("dataWidget", !m.optBoolean("kiosk", false)), // absent: off where the phone is locked to its apps (School/work), on elsewhere
                    nowStrip = m.optBoolean("nowStrip", !m.optBoolean("kiosk", false)),
                    alarms = m.optBoolean("alarms", true),
                    plainWall = m.optBoolean("plainWall", false),
                )
            }
            val segs = o.optJSONArray("segments")?.let { a ->
                (0 until a.length()).map {
                    val s = a.getJSONObject(it)
                    Segment(s.getLong("from"), s.getLong("to"), s.getString("mode"))
                }
            } ?: emptyList()
            val pattern = o.optJSONObject("pattern")?.let { p ->
                val days = mutableMapOf<Int, List<PatSeg>>()
                val d = p.getJSONObject("days")
                for (k in d.keys()) {
                    val arr = d.getJSONArray(k)
                    days[k.toInt()] = (0 until arr.length()).map {
                        val s = arr.getJSONArray(it)
                        PatSeg(s.getInt(0), s.getInt(1), s.getString(2))
                    }
                }
                Pattern(p.getString("tz"), days)
            }
            return Config(
                version = o.optLong("version", 0),
                modes = modes,
                base = o.optString("base", "day"),
                segments = segs.sortedBy { it.from },
                windowEnd = o.optLong("windowEnd", segs.maxOfOrNull { it.to } ?: 0L),
                pattern = pattern,
                protectExtra = strings(o.optJSONArray("protectExtra")),
                unprotect = strings(o.optJSONArray("unprotect")),
                restrictions = if (o.has("restrictions")) strings(o.getJSONArray("restrictions")) else null,
                override = o.optString("override", "").ifEmpty { null },
                alarmVolume = o.optInt("alarmVolume", 0).coerceIn(0, 7),
                timeLocal = o.optBoolean("timeLocal", false),
                lat = o.optJSONObject("location")?.takeIf { it.has("lat") && it.has("lon") }?.optDouble("lat"),
                lon = o.optJSONObject("location")?.takeIf { it.has("lat") && it.has("lon") }?.optDouble("lon"),
                notesHide = strings(o.optJSONArray("notesHide")),
                spotifyClientId = o.optString("spotifyClientId", ""),
                wakeKey = o.optJSONObject("wake")?.optString("key", "").orEmpty(),
                unlockKey = o.optJSONObject("unlock")?.optString("key", "").orEmpty(),
                unlockModes = strings(o.optJSONObject("unlock")?.optJSONArray("modes")).toList(),
                contacts = (o.optJSONArray("contacts") ?: JSONArray()).let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val x = a.optJSONObject(i) ?: return@mapNotNull null
                        val nums = strings(x.optJSONArray("numbers")).toList()
                        if (x.optString("id").isEmpty() || x.optString("name").isEmpty() || nums.isEmpty()) null
                        else ManagedContact(x.getString("id"), x.getString("name"), nums, x.optBoolean("fixed", true), x.optBoolean("emergency", false))
                    }
                },
                spotifyRefresh = o.optString("spotifyRefresh", ""),
                idleDryRun = o.optBoolean("idleDryRun", false),
                appCommands = (o.optJSONArray("appCommands") ?: JSONArray()).let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val x = a.optJSONObject(i) ?: return@mapNotNull null
                        AppCmd(x.optString("id"), x.optString("kind"), x.optString("pkg"), x.optString("name"), x.optString("url"), x.optString("sha256"), x.optLong("size", 0), if (x.optString("kind") == "sysupdate") x.toString() else "",
                            at = x.optLong("at", 0), seconds = x.optInt("seconds", 0), from = x.optString("from"),
                            text = if (x.optString("kind") == LiveRules.MESSAGE) x.optString("text") else "")
                    }
                },
                look = o.optJSONObject("look")?.let { l ->
                    ParentLook(
                        theme = l.optString("theme").ifEmpty { null }, font = l.optString("font").ifEmpty { null }, menuStyle = l.optString("menuStyle").ifEmpty { null },
                        accent = l.optString("accent").takeIf { it.length == 7 && it[0] == '#' }?.let { h -> h.substring(1).toLongOrNull(16)?.let { (0xFF000000L or it).toInt() } },
                        // the Appearance settings, under the phone's own names (windows, colour, wall, shadow, bars, font_display, font_text, font_label)
                        opts = mapOf("windows" to "windows", "colour" to "colour", "wall" to "wall", "shadow" to "shadow", "bars" to "bars", "font_display" to "fontDisplay", "font_text" to "fontText", "font_label" to "fontLabel")
                            .mapNotNull { (k, j) -> l.optString(j).ifEmpty { null }?.let { k to it } }.toMap(),
                    ).takeIf { it.theme != null || it.font != null || it.menuStyle != null || it.accent != null || it.opts.isNotEmpty() }
                },
                keepRunning = if (o.has("keepRunning")) strings(o.optJSONArray("keepRunning")) else null,
                radioStations = o.optJSONArray("radioStations")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { x -> RadioStation(x.optString("name"), x.optString("url")).takeIf { it.name.isNotBlank() && it.url.startsWith("https://") } } } },
                pinned = (o.optJSONArray("pinned") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } },
                autoUpdate = o.optJSONObject("autoUpdate")?.let { u ->
                    AutoUpdate(u.optBoolean("on", true), u.optBoolean("data", false), u.optInt("atMin", 180).coerceIn(0, 1439), (u.optJSONArray("exclude") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }, u.optInt("lenMin", 60).coerceIn(10, 480))
                },
                whatsapp = o.optJSONObject("whatsapp")?.let { w ->
                    WaConfig(
                        all = w.optBoolean("all", false),
                        allowed = (w.optJSONArray("allowed") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } },
                        perMinute = w.optInt("perMinute", 5),
                        perDay = w.optInt("perDay", 200),
                        setup = w.optString("setup", "smartphone"),
                        who = w.optString("who", "people"),
                        tagSent = w.optBoolean("tagSent", false),
                        tagName = w.optString("tagName", ""),
                        adminGroup = w.optString("adminGroup", ""),
                        setupWindow = w.optJSONObject("setupWindow")?.let { SetupAllow(it.optLong("allowedUntil", 0), it.optInt("extraMin", 0), it.optInt("endRev", 0)) },
                    )
                },
            )
        }
    }
}

/** What a parent set for the phone's look (ids as strings; the phone checks them against what it has). The accent is an ARGB colour. */
data class ParentLook(val theme: String? = null, val font: String? = null, val menuStyle: String? = null, val accent: Int? = null, val opts: Map<String, String> = emptyMap())

/** One job from HA for the app installer: install (or update) an app from a download address, or remove one. */
/** [extra] is the whole command for kinds with more fields (sysupdate). The live kinds (ring, message) use [at], [seconds], [from] and [text] instead, so a message's text is not kept twice. */
data class AppCmd(val id: String, val kind: String, val pkg: String, val name: String, val url: String, val sha256: String, val size: Long, val extra: String = "",
    val at: Long = 0, val seconds: Int = 0, val from: String = "", val text: String = "")

/** Extra time with a chosen mode. Applied as a union with the scheduled mode, so it never reduces access. */
data class Boost(val mode: String, val until: Long)
