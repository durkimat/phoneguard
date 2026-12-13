package io.github.durkimat.phoneguard.launcher

import io.github.durkimat.phoneguard.core.ContactRules
import io.github.durkimat.media.Graphemes
import io.github.durkimat.media.Rich
import io.github.durkimat.phoneguard.alarm.Alarm
import io.github.durkimat.phoneguard.alarm.AlarmMath
import io.github.durkimat.phoneguard.alarm.ClockPrefs
import io.github.durkimat.phoneguard.alarm.Stopwatch
import io.github.durkimat.phoneguard.alarm.TimerState
import io.github.durkimat.phoneguard.alarm.Tones

import io.github.durkimat.phoneguard.core.OpenConfig
import io.github.durkimat.phoneguard.calendar.AgendaItem
import io.github.durkimat.phoneguard.calendar.Cal
import io.github.durkimat.phoneguard.calendar.CalEvent
import io.github.durkimat.phoneguard.calendar.CalInfo
import io.github.durkimat.phoneguard.mail.MailAccount
import io.github.durkimat.phoneguard.mail.MailHeader
import io.github.durkimat.phoneguard.mail.Presets as MailPresets

/**
 * The launcher's behaviour, with no drawing and no Android classes, so it is unit tested and any skin
 * can sit on top of it. A skin shows [screen], [items] and [selected], and tells the model which key
 * was pressed. The model says what should happen next.
 */
/** A music provider: each has its own Now playing screen and menu. */
enum class Provider { RADIO, SPOTIFY, LOCAL }

/** The Music menu's name for the songs copied to the phone. */
const val MY_MUSIC = "My music"
private const val COPY_MUSIC = "Copy music (USB)"
private const val HOME_LIBRARY = "Home library"
private const val STOP_COPYING = "Stop copying"

enum class Screen { HOME, MENU, SETTINGS, THEME, FONT, MENUSTYLE, APPEARANCE, CHOICE, CONTACTS, CONTACT, MESSAGES, INBOX, THREAD, WRITE, TYPING, CALC, CALLLOG, DIAL, CALL, CALLMENU, WHATSAPP, WAPAIR, WASET, WASETUP, WAREMOVE, CHAT, WANAMES, APPS, GAMES, SNAKE, PAIRS, SHOOTER, SEEDS, GAMEHELP, WEATHER, BATTERY, NOTES, NOTE, MUSIC, MUSICMENU, PLAYLISTS, DEVICES, SEARCHRES, SOUNDTEST, RUNNING, WIFI, WIFINET, BT, BTDEV, RADIO, RADIOBROWSE, RADIORES, CONNECTIONS, RADIOMENU, SPOTIFYMENU, CALENDAR, CALMENU, CALMONTH, EVENT, EVMENU, FORM, MAILBOX, MAILLIST, MAILMSG, MAILMENU, FIRSTRUN, PHONETYPE, OPENOPTS, TIMEZONE, LANGUAGE, DATA, LOOK, SOUNDSET, THISPHONE, WHEREPLACES, WHEREDETAIL, WHEREJOURNEYS, WHERELEGS, WHEREMAP, DATAAPPS, CLOCK, ALARMS, TIMER, STOPWATCH, RING, POWERMENU, EXTRAS, PHONEMENU, SPMARKS, KEYHELP, ABOUT, OPTIONS, LOCAL, LOCALNAMES, LOCALTRACKS, LOCALMENU, HOMELIB }

/** [id] is the phone's contact id (0 in tests or unsaved); [fixed]: set by the parent, not to be changed; [emergency]: offered on the lock screen. */
data class Contact(val name: String, val numbers: List<String>, val id: Long = 0, val fixed: Boolean = false, val emergency: Boolean = false)

enum class CallPhase { RINGING, DIALING, ACTIVE, ENDED }

/** The call on screen. [startedAt] is when it was answered (epoch ms), [seconds] its length once ended. */
data class CallInfo(
    val number: String, val name: String?, val phase: CallPhase,
    val startedAt: Long = 0, val seconds: Int = 0, val muted: Boolean = false, val speaker: Boolean = false,
)

/** One call in the log: [type] is 1 received, 2 dialled, 3 missed. */
data class CallEntry(val number: String, val name: String, val type: Int, val date: Long)

/** One text message. [mine] is true for messages this phone sent. */
/** [sender] is who wrote it in a group (empty otherwise); the text does not repeat it. */
typealias Msg = io.github.durkimat.wacore.WaMsg

/** A conversation with one number, oldest message first. */
/** How many steps of screen brightness Settings offers. */
const val BRIGHTNESS_STEPS = 5

data class Convo(val address: String, val name: String, val msgs: List<Msg>, val unread: Int, val group: String = "", val replyName: String = "", val members: List<String> = emptyList()) {
    /** What tells this conversation from the others: a group shares its members' numbers with their own conversations. */
    val id: String get() = group.ifEmpty { address }
    /** Who a reply goes to, by name: in a group, everyone. */
    val writeTo: String get() = name
}

/** A colour scheme: LCD background and ink. Plain ints so the model stays free of Android classes. */
/**
 * A colour set. `skin` picks the drawing style (a plain Nokia screen, or the classic-Mac desktop with windows); `desk` and `desk2`
 * are the two dither colours behind the windows, `accent` is the colour of held spectrum peaks, and `font` is the typeface a
 * theme prefers until the user picks one.
 */
data class Theme(
    val id: String, val name: String, val lcd: Int, val ink: Int,
    val skin: String = "nokia", val desk: Int = lcd, val desk2: Int = lcd, val accent: Int = ink, val font: String? = null,
)

object Themes {
    val all = listOf(
        Theme("green", "Green", 0xFF9DC25A.toInt(), 0xFF1A2A08.toInt()),
        Theme("grey", "Grey", 0xFFCFD3CC.toInt(), 0xFF1A1A1A.toInt()),
        Theme("amber", "Amber", 0xFF1A1200.toInt(), 0xFFFFB52E.toInt()),
        Theme("orange", "Orange", 0xFFF2A33A.toInt(), 0xFF3A1A00.toInt()),
        Theme("mac", "Classic Mac", 0xFFFAFAF5.toInt(), 0xFF111111.toInt(), "mac", 0xFF8E8E8E.toInt(), 0xFFCFCFCF.toInt(), 0xFFD42A1E.toInt(), "pixelify"),
        Theme("macdark", "Classic Mac dark", 0xFF222226.toInt(), 0xFFEDEDE6.toInt(), "mac", 0xFF050505.toInt(), 0xFF2E2E34.toInt(), 0xFFFF5A4A.toInt(), "pixelify"),
        Theme("calm", "Calm cards", 0xFF18222E.toInt(), 0xFFFFFFFF.toInt(), "calm", accent = 0xFFB9D6F2.toInt(), font = "inter"), // its real colours come from the wallpaper
    )
    const val DEFAULT = "green"
    fun byId(id: String?): Theme = all.firstOrNull { it.id == id } ?: all.first { it.id == DEFAULT }
}

/** How the main menu is drawn: a plain list, or a grid of pixel icons with the chosen name underneath. */
data class MenuStyle(val id: String, val name: String)

object MenuStyles {
    val all = listOf(MenuStyle("list", "List"), MenuStyle("grid", "Grid"), MenuStyle("text", "List, no icons"))
    const val DEFAULT = "list"
}

/** How a screen's entries are laid out. The model tells every skin, so key handling and drawing always agree. */
enum class Layout { LIST, GRID, CUSTOM, CARDS, CROSS }
/** How far the home screen's data line moves down in the Mac look (design pixels): its title bar and frame take the top. */
const val DATA_MAC_SHIFT = 46f
/** Where the data strip's rows start: [DATA_MAC_SHIFT] lower in the Mac look; the other looks sit 5 px lower so it is centred between the status line and the weather band. */
fun dataY(mac: Boolean) = if (mac) DATA_MAC_SHIFT else 5f
/** The home screen's weather group: its centre line (design pixels), above the clock in every look (the Mac look's clock sits 26 px lower to make room). */
fun weatherCy(mac: Boolean) = if (mac) 174f else 134f
/** The clock's baseline. */
fun clockY(mac: Boolean) = if (mac) 296f else 274f
/** The date's baseline. Without a Mac title bar it has one place, spaced from the alarm and timer line under the clock; under a title bar it moves down only when that line shows. */
fun dateY(titled: Boolean, lineUnderClock: Boolean) = if (!titled) DATE_BASE else if (lineUnderClock) 352f else 332f
const val DATE_BASE = 348f
/** The slot for Now playing, the next event and the rain note: where the weather used to be, the same in every look. */
fun homeSlotY(@Suppress("UNUSED_PARAMETER") mac: Boolean) = 392f
/** The box of zone 5 (the strip), its highlight and its touch area, and how long the slide between its pages takes. */
const val NOW_TOP = 366f
/** The height of the highlight boxes in the top bar (design pixels); the symbols sit on a middle line of 23. */
/** The plain top bar's clock: its size, baseline and widest allowed width. Alarms and the timer show under the home clock, not in the bar. */
const val BAR_CLOCK_SIZE = 27f
const val BAR_CLOCK_BASE = 32f
const val BAR_CLOCK_ROOM = 83f
const val BAR_BOX_TOP = 4f
const val BAR_BOX_BOTTOM = 42f
const val NOW_BOTTOM = 478f
/** Zone 5's two text lines (baselines), a lone line's baseline, the progress bar's top and the dots' centre. */
const val NOW_LINE1 = 402f
/** Every line in the strip (music, radio and calendar) has this one size and weight. */
const val NOW_SIZE = 28f
const val NOW_BOLD = true
const val NOW_LINE2 = 436f
const val NOW_LONE = 420f
const val NOW_BAR_TOP = 446f
const val NOW_DOTS_Y = 468f
/** Long lines in the strip: true = when either line needs to scroll, both scroll TOGETHER (same offset and timing, one shared travel equal to the longer overflow); false = only the title (line 2) scrolls and a long first line is cut with "...". */
const val NOW_SYNC_SCROLL = true
/** With [NOW_SYNC_SCROLL]: false = the shorter line travels the full shared distance too (it may slide partly off the side); true = it stops once its own end has been shown. */
const val NOW_SHORT_STAYS = false
/** Zone 6 (the counts): its highlight box and its touch band. The symbols themselves are drawn where they always were (centre y 512). */
const val ACT_BOX_TOP = 484f
const val ACT_BOX_BOTTOM = 544f
const val ACT_TAP_TOP = 480f
const val ACT_TAP_BOTTOM = 556f
const val NOW_SLIDE_MS = 300L
/** How many lines of the keys help fit on the screen. */
const val KEYHELP_LINES = 12
/** The row that opens the photo chooser, among the wallpapers. */
const val PICK_PHOTO = "pick"
/** The picture for a menu row, by how the row begins. The first that fits is used. */
private val ROW_ICONS = listOf(
    "Sound test" to "sound", "Sound" to "sound", "Look" to "look", "Connections" to "connections", "This phone" to "phone", "Running Apps" to "apps",
    "Theme" to "look", "Font" to "text", "Menu style" to "apps", "Appearance" to "gallery", "Brightness" to "look", "Ringer mode" to "notes", "Calls" to "calls", "Messages" to "messages",
    "Media volume" to "music", "Call volume" to "calls", "Battery" to "battery", "Screen lock" to "lock", "Time zone" to "globe", "Language" to "chat",
    "Typing" to "text", "Phone options" to "phone", "Phone type" to "phone", "Android settings" to "settings", "About phone" to "about",
    "Wi-Fi" to "connections", "Bluetooth" to "bluetooth", "Mobile data" to "data", "Texts" to "messages", "Write message" to "write", "WhatsApp" to "chat",
    "Notices" to "notes", "Email" to "mail", "Call log" to "calls", "Contacts" to "contacts", "Keys help" to "about", "Alarms" to "alarm", "Timer" to "alarm",
    "Stopwatch" to "alarm", "Set time" to "globe", "Internet Radio" to "radio", "Spotify" to "music", "My music" to "music", "Sleep timer" to "alarm", "Bar shows" to "music",
)
const val GRID_COLS = 3
/** Rows of tiles on screen at once; more rows scroll vertically. */
const val GRID_ROWS = 3
// The grid on the 480 by 640 design grid: where it starts and how big a tile is.
const val GRID_LEFT = 10f
const val GRID_TOP = 108f
const val GRID_TILE_W = 148f
const val GRID_TILE_H = 128f
const val GRID_GAP = 8f

/** The entry the launcher adds to its own menu; it opens the launcher's Settings, not an app. */
const val SETTINGS_PKG = "pg:settings"
/**
 * What About phone shows: the [version] running; whether this phone has a parent to check in with; when it [lastCheck]ed and how
 * that went; the latest [update] of Phone Guard in words ("" for none); and whether a check asked for here is under way.
 */
/** [system] is the phone's system in words; [update] is only what is under way now (versions are shown from what runs, never from history). */
data class AboutInfo(val version: String, val canCheck: Boolean, val lastCheck: String = "", val update: String = "", val checking: Boolean = false, val system: String = "", val number: String? = null) {
    val body: String get() = (if (number == null) "" else "My number: ${number.ifEmpty { "the SIM does not say" }}\n\n") + (if (system.isEmpty()) "" else "System: $system\n\n") + if (!canCheck) "This phone is not managed by a parent, so there is nothing to check in with." else
        "Last check-in: " + (if (checking) "checking now..." else lastCheck.ifEmpty { "not yet" }) + (if (update.isEmpty()) "" else "\n\n$update")
}
/** A button under the write screen's text box; [label] is what the left soft key says while it has the focus. */
enum class WriteButton(val label: String) { MIC("Speak"), EMOJI("Emoji"), STICKER("Stickers"), PHOTO("Photo") }
/** How many text lines of a message page its picture takes. */
const val PICTURE_LINES = 8
const val CAMERA_PKG = "pg:camera"
const val GALLERY_PKG = "pg:gallery"
const val MUSIC_PKG = "pg:music"
const val WHERE_PKG = "pg:where"
const val NOTES_PKG = "pg:notes"
const val CALENDAR_PKG = "pg:calendar"
const val CLOCK_PKG = "pg:clock"
const val MAIL_PKG = "pg:mail"
const val RUNNING_PKG = "pg:running"
val CAMERA_APPS = setOf("org.lineageos.aperture", "com.android.camera2", "org.lineageos.snap", "com.android.camera")
const val WEATHER_PKG = "pg:weather"
/** Rows that fit between the title bar and the soft keys. */
const val LIST_VISIBLE = 7
const val GAMES_PKG = "pg:games"
const val APPS_PKG = "pg:apps"
const val EXTRAS_PKG = "pg:extras"
const val CALC_PKG = "pg:calculator"
const val CALLLOG_PKG = "pg:calllog"

/** The keys a keypad phone has, however the hardware reports them. */
enum class Key { UP, DOWN, LEFT, RIGHT, OK, SOFT_LEFT, SOFT_RIGHT, CALL, END, STAR, POUND, DIGIT }

data class MenuItem(val pkg: String, val label: String)

/** An app that looks to be running in the background, with a short state ("playing", "paused", "busy" or minutes since use). */
data class RunningApp(val pkg: String, val label: String, val state: String)

/** A Wi-Fi network, saved (id >= 0) and/or in range; level 0 to 4 when in range, -1 when not. */
data class WifiNet(val ssid: String, val id: Int, val saved: Boolean, val secured: Boolean, val level: Int, val connected: Boolean, val inRange: Boolean, val caps: String)

/** A Bluetooth device: paired or just found, and whether it is connected now. */
data class BtDev(val address: String, val name: String, val bonded: Boolean, val connected: Boolean, val kind: Int = 0)

sealed class Action {
    /** Nothing to do, or the key is not ours. */
    object None : Action()
    /** The screen changed: redraw. */
    object Redraw : Action()
    data class Launch(val pkg: String) : Action()
    /** Open the call log or dialler (the green key). */
    object CallKey : Action()
    /** Ring the voicemail box (key 1 held on the home screen). */
    object Voicemail : Action()
    /** Choose a photo to send with the text being written. */
    object PickPhoto : Action()
    /** A picture message, or one to several people ([group] is that conversation, empty for one person). */
    data class SendMms(val to: List<String>, val group: String, val body: String, val photo: String) : Action()
    /** Send again a text that did not go. */
    data class Resend(val to: String, val msg: Msg, val members: List<String>, val group: String, val photo: String) : Action()
    /** The user chose a theme: the activity saves it and redraws. */
    data class SaveTheme(val id: String) : Action()
    data class SaveFont(val id: String) : Action()
    data class SaveMenuStyle(val id: String) : Action()
    /** An Appearance setting was chosen: [key] is one of [Choices.keys], [id] empty for "same as Font". */
    data class SaveOption(val key: String, val id: String) : Action()
    /** Choose one of the phone's photos for the calm cards wallpaper. */
    object PickWallpaper : Action()
    /** First-run: the person chose the Open phone. */
    object ChooseOpen : Action()
    /** First-run: the person chose the Family phone (starts the pairing screen). */
    object StartFamily : Action()
    data class SetTimeZone(val id: String) : Action()
    /** Screen lock: set or change the PIN (current is empty when none was set), remove it, ask Android to confirm the PIN once for parent control, or open Android's own set-PIN screen (an Open phone). */
    data class SetLockPin(val current: String, val pin: String) : Action()
    data class RemoveLockPin(val current: String) : Action()
    object ConfirmLockForParent : Action()
    object LockLoad : Action()
    /** Mobile data plan: the activity fills in the plan, the SIMs and the renewal date; or saves what the form collected. */
    object DataLoad : Action()
    object DataByApp : Action()
    data class SaveDataPlan(val plan: io.github.durkimat.phoneguard.core.DataPlan) : Action()
    object OpenAndroidLock : Action()
    data class SetLanguage(val tag: String) : Action()
    /** Factory reset behind "switch the phone type". */
    object EraseAndRestart : Action()
    /** An Open phone's own option (sound, notifications, ...). */
    data class SaveOpenOption(val key: String, val value: String) : Action()
    data class SavePreset(val id: String) : Action()
    data class SavePredictive(val on: Boolean) : Action()
    data class SaveSpeaker(val shown: Boolean) : Action()
    /** Start linking WhatsApp: this is the account's phone number (digits, with country code). */
    data class PairWa(val number: String) : Action()
    /** The setup window (SIM method): start it, open the official app inside it, end it. */
    object SetupStart : Action()
    object SetupOpenOfficial : Action()
    object SetupEnd : Action()
    object UninstallOfficial : Action()
    /** Unlink WhatsApp from the account. */
    object UnlinkWa : Action()
    /** Refresh WhatsApp names and ask for older messages, without unlinking. */
    object ResyncWa : Action()
    /** Forget the words learned from what the owner typed. */
    object ForgetWords : Action()
    /** The owner chose how senders' names are shortened in chat previews. */
    data class SaveNameStyle(val id: String) : Action()
    /** The WhatsApp list was opened: the activity connects the bridge on demand. */
    object WaOpen : Action()
    /** A WhatsApp chat was opened: mark it read. */
    data class WaRead(val chat: String) : Action()
    /** A text conversation was opened: its messages count as read (the phone's own read flag is not ours to write). */
    data class SmsRead(val address: String) : Action()
    /** Remove texts from this phone: the ones given, or with [all] everything in the conversation [id]. */
    data class DeleteMessages(val id: String, val msgs: List<Msg>, val all: Boolean) : Action()
    /** Remove one entry of the call log, or (null) every entry. */
    data class DeleteCalls(val call: CallEntry?) : Action()
    /** Send a WhatsApp message to a chat (a number, or "g" + a group id). */
    data class SendWa(val chat: String, val body: String) : Action()
    /** Start a call to this number. */
    data class Call(val number: String) : Action()
    object Answer : Action()
    object Reject : Action()
    object EndCall : Action()
    object ToggleSpeaker : Action()
    object ToggleMute : Action()
    /** Send a key tone during a call. */
    data class Dtmf(val tone: Char) : Action()
    /** Call volume up (+1) or down (-1). */
    data class CallVolume(val delta: Int) : Action()
    object SilenceRing : Action()
    /** The call screen is finished with. */
    object CloseCall : Action()
    /** The ring screen: snooze the alarm (nine minutes) or stop it. */
    object AlarmSnooze : Action()
    object AlarmStop : Action()
    /** The power menu (long press of the power key): switch the phone off, restart it, or close the menu. */
    /** A real Stop of the music provider shown (long press of OK on Now playing, or the "Stop music" row). */
    data class MusicStop(val provider: Provider) : Action()
    /** The songs on the phone: read the list again, play some of them, delete one, open Android's USB choice, shuffle and repeat. */
    object LocalLoad : Action()
    data class LocalPlay(val songs: List<io.github.durkimat.phoneguard.core.Track>, val index: Int, val from: String, val shuffle: Boolean) : Action()
    data class LocalDelete(val track: io.github.durkimat.phoneguard.core.Track) : Action()
    object UsbTransfer : Action()
    /** Music on a server at home: look for servers, read one of its folders, copy to the phone, stop copying. */
    object HomeServers : Action()
    data class HomeFolder(val server: io.github.durkimat.phoneguard.core.DlnaServer, val id: String) : Action()
    data class HomeCopy(val server: io.github.durkimat.phoneguard.core.DlnaServer, val item: io.github.durkimat.phoneguard.core.DlnaItem) : Action()
    object HomeStopCopy : Action()
    object LocalShuffle : Action()
    object LocalRepeat : Action()
    object PowerOff : Action()
    object PowerRestart : Action()
    object PowerClose : Action()
    /** Show a message's picture, sticker, GIF or video full screen. [who] and [caption] are for the viewer's title and strip. */
    data class WaViewMedia(val path: String, val kind: String, val animated: Boolean, val seconds: Int, val who: String, val caption: String) : Action()
    /** Fetch a message's media: the child pressed OK on one that is not on the phone yet. */
    data class WaGetMedia(val chat: String, val mid: String) : Action()
    /** An emoji went into the message from the emoji box: it moves to the front of "Recent" for next time. */
    data class EmojiUsed(val id: String) : Action()
    /** The sticker picker, opened from the write screen. */
    object PickSticker : Action()
    /** About phone is open: gather its facts. */
    object AboutLoad : Action()
    /** About phone's "Check now": check in with the parent, which also tries a waiting update. */
    object CheckNow : Action()
    /** Open the themed camera. */
    object OpenCamera : Action()
    /** Open the gallery of the phone's pictures and videos. */
    object OpenGallery : Action()
    object MusicPlayPause : Action()
    object MusicNext : Action()
    object MusicPrevious : Action()
    data class MusicVolume(val up: Boolean) : Action()
    object SpSignIn : Action()
    object SpSignOut : Action()
    data class SpLoad(val kind: String) : Action()
    data class SpSearch(val query: String) : Action()
    data class SpPlay(val uri: String) : Action()
    /** A playlist was pinned or unpinned on the Playlists screen: the phone remembers it. */
    data class SpPin(val uri: String, val pinned: Boolean) : Action()
    /** "Navigate": look a place up, or plan the way there. */
    data class WhereSearch(val query: String) : Action()
    /** A kind of place was asked for with no position: the town the child named is found, then the kind of place around it. */
    data class WhereTown(val town: String, val query: String) : Action()
    data class WhereRoute(val to: io.github.durkimat.phoneguard.where.Place, val time: String? = null) : Action()
    /** The `#` key on a playlist: download it for offline listening, or remove the download. */
    data class SpOffline(val uri: String, val name: String, val remove: Boolean) : Action()
    /** Play radio preset n (0 is the first). */
    object DataToggle : Action()
    /** Hold a digit on radio Now playing: the playing station becomes that preset (1 to 9). */
    data class RadioStore(val slot: Int) : Action()
    data class RadioPlay(val index: Int) : Action()
    data class RadioPlayUrl(val name: String, val url: String) : Action()
    data class RadioLoad(val kind: String, val arg: String) : Action()
    data class RadioSearch(val query: String) : Action()
    /** Add a station to the child's own list, or take it off. */
    data class RadioFav(val name: String, val url: String) : Action()
    object RadioFavCurrent : Action()
    data class SpTransfer(val id: String, val name: String) : Action()
    object SpShuffle : Action()
    object SpRepeat : Action()
    /** Stop a running app (the Running Apps screen). */
    data class KillApp(val pkg: String) : Action()
    /** Wi-Fi and Bluetooth (the activity does the work and refreshes the lists). */
    object WifiLoad : Action()
    object WifiToggle : Action()
    data class WifiConnect(val id: Int) : Action()
    data class WifiForget(val id: Int) : Action()
    data class WifiJoin(val ssid: String, val password: String, val caps: String, val id: Int) : Action()
    object BtLoad : Action()
    object BtSearch : Action()
    object BtToggle : Action()
    data class BtPair(val address: String) : Action()
    data class BtConnect(val address: String, val connect: Boolean) : Action()
    data class BtForget(val address: String) : Action()
    /** Step the sleep timer: off, 15, 30, 60 minutes. */
    object SleepStep : Action()
    object SpectrumToggle : Action()
    /** Play a test tone: 0 loudspeaker, 1 call speaker, 2 earpiece. */
    data class SoundTest(val route: Int) : Action()
    /** Open the app a notification came from, and clear it. */
    data class OpenNote(val key: String) : Action()
    data class ClearNote(val key: String) : Action()
    object ClearNotes : Action()
    /** Place a call to the number just dialled. */
    data class PlaceCall(val number: String) : Action()
    /** Send this text message. */
    data class Send(val to: String, val body: String) : Action()
    /** Load the calendar's events for this window (epoch ms), save one, or delete one (the activity does it and refills the model). */
    data class CalLoad(val from: Long, val to: Long) : Action()
    data class CalSave(val event: CalEvent) : Action()
    data class CalDelete(val id: Long) : Action()
    /** Save a contact ([id] 0: a new one) or delete one; the activity does it and the list is read again. */
    data class ContactSave(val id: Long, val name: String, val numbers: List<String>) : Action()
    data class ContactDelete(val id: Long) : Action()
    /** Mail: check the server (force: even if checked lately), fetch a message's text, send, mark read or unread, delete, sign in with a new account, forget the account. */
    data class MailSync(val force: Boolean) : Action()
    data class MailFetch(val sent: Boolean, val uid: Long) : Action()
    data class MailSend(val to: List<String>, val subject: String, val body: String) : Action()
    data class MailSeen(val uid: Long, val seen: Boolean) : Action()
    data class MailDelete(val sent: Boolean, val uid: Long) : Action()
    data class MailSetup(val account: MailAccount, val password: String) : Action()
    object MailRemove : Action()
}

class LauncherModel(
    items: List<MenuItem> = emptyList(),
    val contactsApp: String? = "com.android.contacts",
    val messagesApp: String? = "com.android.messaging",
    /** The stock Phone app: with our app as the phone's dialler it cannot work, so its menu entry opens our dial screen. */
    val dialerApp: String? = "com.android.dialer",
) {
    var screen = Screen.HOME
        private set
    var items: List<MenuItem> = items
        private set
    var selected = 0
        private set

    /** One step of the way back: the screen to return to and the row that was selected on it. */
    private data class Frame(val screen: Screen, val selected: Int)
    private val trail = ArrayDeque<Frame>()
    /** How many screens sit behind this one (a stacked-window skin draws a close box when there is something to close back to). */
    val depth: Int get() = trail.size
    /** The screens Back will walk through, oldest first (the navigation tests check the rule against it). */
    internal val wayHere: List<Screen> get() = trail.map { it.screen }
    /** Opens [to] (on row [row]) on top of the current screen, remembering where we are so Back comes back to the same row. */
    private fun enter(to: Screen, row: Int = 0) {
        remember()
        trail.addLast(Frame(screen, selected)); screen = to; selected = row
        if (row == 0 && to in rememberRow) selected = (positions[to] ?: 0).coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    }
    /** The lists that open again where the person left them (until the phone goes home): the menu, Settings and its groups. */
    /**
     * A step forward to [to]. Back retraces the way the person came (the owner's rule, docs/navigation-rules.md), so the way here
     * is remembered. The one thing not kept twice is a [tabs] screen: arriving at one that is already on the way here drops back
     * to it, so that cycling the dialler or returning to Now playing cannot pile up a loop for Back to walk round.
     * Use this for every move to another screen and [leave] for Back. Do not assign [screen] directly.
     */
    private fun goTo(to: Screen, row: Int = 0) {
        when {
            to == screen -> selected = row
            to in tabs && trail.any { it.screen == to } -> leaveTo(to, row)
            else -> enter(to, row)
        }
    }
    private val tabs = setOf(Screen.MUSIC, Screen.DIAL, Screen.CALLLOG, Screen.CONTACTS, Screen.WIFI, Screen.BT)
    /** From a text-message notification: our own Inbox (never the phone's Messages app), on top of the note it came from. */
    fun openInbox() { noteOpened(); goTo(Screen.INBOX) }
    /** A notification was opened and so is gone: the note's own page drops out of the way back. */
    fun noteOpened() { if (screen == Screen.NOTE) leave() }
    private val rememberRow = setOf(Screen.MENU, Screen.SETTINGS, Screen.LOOK, Screen.SOUNDSET, Screen.CONNECTIONS, Screen.THISPHONE)
    private val positions = HashMap<Screen, Int>()
    private fun remember() { if (screen in rememberRow) positions[screen] = selected }
    /** Back to a screen further down the trail, dropping its own frame and everything above it; with no such frame it is simply shown. */
    private fun leaveTo(target: Screen, row: Int) {
        val i = trail.indexOfLast { it.screen == target }
        if (i >= 0) while (trail.size > i) trail.removeLast()
        screen = target; selected = row
    }
    /** Back: returns to the screen below and the row it was on, or home when there is nothing below. */
    private fun leave() { onPreviewStop(); shownPopup = null; box = null; remember(); val f = trail.removeLastOrNull(); if (f == null || f.screen == Screen.HOME) goHome() else { screen = f.screen; selected = f.selected } }

    /** The allowed apps that are not in the main menu, shown under "Android Apps". */
    var apps: List<MenuItem> = emptyList()

    fun setItems(list: List<MenuItem>) {
        items = list
        // only the app menu is as long as this list: trimming the selection on any other screen pulled it back to
        // the menu's length (seven rows) every time the launcher redrew, so longer lists opened the wrong entry
        if (screen == Screen.MENU) selected = selected.coerceIn(0, (list.size - 1).coerceAtLeast(0))
    }

    /** The id of the theme in use. The activity sets it from storage at start. */
    var theme: String = Themes.DEFAULT

    var font: String = Fonts.DEFAULT
    /** [MenuStyles]: the main menu as a list or as a grid of icons. */
    var menuStyle: String = MenuStyles.DEFAULT
    /** An accent colour a parent set, replacing the theme's (null: the theme's own). */
    var accent: Int? = null
    /** Window frame, colour, wallpaper, shadow, analyser and the three typefaces (see [Style]). */
    var style: Style = Style()
    /** The Mac look with striped windows: the stripes are on the top bar, wrapping its symbols, and the home screen has no title bar of its own. */
    val stripedTopBar: Boolean get() = Themes.byId(theme).skin == "mac" && style.windows == "stripes"
    /** The home screen sits under a Mac title bar, so what is on it starts lower. */
    val homeTitled: Boolean get() = Themes.byId(theme).skin == "mac" && !stripedTopBar
    private var choiceKey = ""
    /** The picture for what is playing, when there is one (Now playing only). */
    var art: io.github.durkimat.phoneguard.music.Art? = null
    /** The parent's setting for the mode in force: a plain wallpaper, whatever was chosen. */
    var plainWall = false
    /** The wallpaper calm cards shows. */
    val wallId: String get() = if (plainWall) CalmChoices.PLAIN else style.calmWall
    /** Whether a photo has been set up as a wallpaper (the activity knows). */
    var wallPhotoThere = false

    /** The phone's contacts, sorted by name. The activity fills this in. */
    var contacts: List<Contact> = emptyList()
    private var contact: Contact? = null
    /** Inside the dialler: the dial pad, the calls and the contacts, which Left cycles through and Back leaves together. */
    private var dialler = false

    /** Whether the Settings list offers Android's own settings (only where touch works: Android's screens are made for it). */
    var androidSettings = false
    /** The Settings groups and what is in each, every one numbered 1.. in the order shown (rows come and go with the mode and the edition). */
    private fun groupRows(on: Screen): List<String> = when (on) {
        Screen.LOOK -> listOf("Theme", "Font", "Menu style", "Appearance", "Brightness")
        Screen.SOUNDSET -> listOf("Ringer mode", "Calls", "Messages", "Media volume", "Call volume", "Sound test")
        Screen.THISPHONE -> listOf("Battery", "Screen lock", "Time zone", "Language", "Typing") + (if (edition == "open") listOf("Phone options") else emptyList()) + (if (edition.isNotEmpty()) listOf("Phone type") else emptyList()) +
            (if (androidSettings) listOf("Android settings") else emptyList()) + "About phone" // last, so the numbers before it do not move
        else -> listOf("Sound", "Look", "Connections", "This phone") + extraItems.filter { it.pkg == RUNNING_PKG }.map { "Running Apps" }
    }

    // ---- Messages state
    /** Conversations, newest first. The activity fills this in. */
    var convos: List<Convo> = emptyList()
    /** WhatsApp: whether the account is linked, the chats (newest first), the count unread and the bridge's state. */
    var waEnabled = false
    /** SIM method: the companion allowed the setup window ([waSetupAvail]) or it is running ([waSetupActive]); whether the official WhatsApp is installed; this phone's own number if Android tells us. */
    var waSetupAvail = false
    var waSetupActive = false
    var waOfficial = false
    /** The companion chose the SIM method (the official app is the account). */
    var waSim = false
    var waSimNumber = ""
    /** Whether an account is linked. Not linked: the WhatsApp entry offers to link one. */
    var waLinked = false
    /** How a sender's name is shortened in the one-line chat previews (see [NameStyle]). */
    var waNameStyle: String = NameStyle.DEFAULT
    /** The pairing code to type into WhatsApp on the owner's other phone, once the bridge has one. */
    var waCode: String? = null
    var waPairNumber = ""
        private set
    var waConvos: List<Convo> = emptyList()
    var waUnread = 0
    var waStatus = ""
    /** A short line under the WhatsApp list when the bridge is not connected. */
    val waNote: String get() = when (waStatus) {
        "connected" -> ""
        "history", "history_sync" -> "Getting your chats..."
        "idle" -> "Idle: updates every 30 min or when opened"
        "connecting" -> "Connecting..."
        "not linked" -> "Not linked yet"
        "paired" -> "Linked"
        "logged_out" -> "Link was removed"
        "error" -> "Not available"
        else -> if (waStatus.startsWith("app state synced")) "" else "Not connected"
    }
    private var threadWa = false
    var writeWa = false
        private set
    /** What to show after "To:" instead of a number (a name), when known. */
    var writeLabel = ""
        private set
    /** Recent calls, newest first. The activity fills this in. */
    var calls: List<CallEntry> = emptyList()
    val calc = Calculator()
    val snake = Snake()
    /** The latest weather, or null when none is set up or it is out of date. */
    var weather: WeatherData? = null
    /** The symbols shown on the home screen, left to right; the skin draws them and a tap on one opens what it stands for. */
    var badges: List<Badge> = emptyList()
    /** True when a list was opened by tapping a symbol on the home screen, so Back goes home. */
    val pairs = Pairs()
    val shooter = Shooter()
    val seeds = Seeds()
    /** The fewest moves to finish pairs (0 = not played) and the best shooter score; the activity saves them. */
    var pairsBest = 0
    var shooterBest = 0
    /** The best snake score on this phone; the activity saves it. */
    var snakeBest = 0
    /** The call being shown, set by the call screen's activity. */
    var call: CallInfo? = null
        private set
    fun setCall(info: CallInfo?) {
        call = info
        if (info == null) { goHome(); return }
        if (screen != Screen.CALLMENU || info.phase != CallPhase.ACTIVE) screen = Screen.CALL
    }
    /** Opens the dial screen with a number already typed (a tel: link, or a button in another app). */
    fun startDial(number: String) { dialNumber = number.filter { it.isDigit() || it in "*#+" }.take(24); goTo(Screen.DIAL) }
    var dialNumber = ""
        private set
    fun clearDial() { dialNumber = "" }
    /** The contact whose number matches what has been dialled, shown under it like a Nokia. */
    val dialName: String? get() {
        if (dialNumber.length < 5) return null
        val d = dialNumber.filter { it.isDigit() }.takeLast(9)
        return contacts.firstOrNull { c -> c.numbers.any { n -> n.filter { it.isDigit() }.takeLast(9) == d } }?.name
    }
    /** Splits text into the lines that fit the screen. The skin sets this, because only it knows the font. */
    var wrapper: (String) -> List<String> = { listOf(it) }
    var pageLines = 11
    /**
     * The open WhatsApp chat is a copy, so that a message arriving cannot shift what is being read. What happens to a message
     * already on it must still show at once: deleted for everyone, edited, or its media fetched. Messages are matched by
     * WhatsApp's id and replaced where they are; none are added, removed or moved.
     */
    fun refreshOpenChat(fresh: List<Convo>) {
        val open = convo?.takeIf { threadWa } ?: return
        val now = fresh.firstOrNull { it.address == open.address }?.msgs?.filter { it.mid.isNotEmpty() }?.associateBy { it.mid } ?: return
        val msgs = open.msgs.map { now[it.mid] ?: it }
        if (msgs == open.msgs) return
        convo = open.copy(msgs = msgs)
        if (screen == Screen.THREAD && scroll > 0 && shownMsg?.let { scroll >= messageLines(it).size } == true) scroll = 0
    }

    /** Whether a media file a message points at is on the phone (the activity's answer; tests give their own). */
    var mediaExists: (String) -> Boolean = { java.io.File(it).isFile }
    /** Messages whose media is being fetched now, by WhatsApp's id. */
    var waFetching: Set<String> = emptySet()

    fun pictureOf(m: Msg): Rich.Picture = Rich.picture(m, mediaExists)

    /**
     * The lines of one message as its page shows them. A picture takes the first [PICTURE_LINES] lines (left empty here, the skin
     * draws it there) and its caption follows, so the ordinary paging of a long message works for a long caption too.
     */
    fun messageLines(m: Msg): List<String> = when {
        m.deleted -> wrapper("This message was deleted")
        pictureOf(m) != Rich.Picture.NONE -> Rich.caption(m).trim().let { c -> List(PICTURE_LINES) { "" } + (if (c.isEmpty()) emptyList() else wrapper(c)) }
        else -> wrapper(m.body)
    } + reactionLines(m)

    /** The reactions to a message on its own line under it: each emoji once, with a count when more than one person sent it. */
    private fun reactionLines(m: Msg): List<String> =
        if (m.deleted || m.reactions.isEmpty()) emptyList()
        else wrapper(Rich.groupReactions(m.reactions).joinToString("  ") { (e, n) -> if (n > 1) "$e $n" else e })

    /** What OK does on the message being read, in the words drawn on its picture; null for a message with none. */
    val pictureHint: String? get() {
        val m = shownMsg?.takeIf { screen == Screen.THREAD } ?: return null
        val name = Rich.kindName(m.kind)
        val length = if (m.kind == "video" && m.seconds > 0) " " + Rich.duration(m.seconds) else ""
        return when (pictureOf(m)) {
            Rich.Picture.NONE -> null
            Rich.Picture.READY -> if (m.kind == "video" || m.kind == "gif") "OK: play$length" else "OK: view"
            Rich.Picture.FETCH -> if (m.mid in waFetching) "Getting..." else "OK: get ${name.lowercase()}$length" + if (m.mediaSize > 0) " (${Rich.size(m.mediaSize)})" else ""
        }
    }

    /** OK on a message with a picture: view it, or ask for it. Null when the message has none (OK then replies, as the left key does). */
    private fun openPicture(c: Convo, m: Msg): Action? = when (pictureOf(m)) {
        Rich.Picture.NONE -> null
        Rich.Picture.READY -> Action.WaViewMedia(m.mediaPath, m.kind, m.animated, m.seconds, if (m.mine) "Me" else m.sender.ifBlank { c.name }, Rich.caption(m).trim())
        Rich.Picture.FETCH -> if (m.mid in waFetching) Action.None else Action.WaGetMedia(c.address, m.mid)
    }
    var scroll = 0
        private set
    private var convo: Convo? = null
    /** The conversation being read, its message on show and how many it has: for the skin to draw. */
    val openConvo: Convo? get() = convo
    val shownMsg: Msg? get() = convo?.msgs?.getOrNull(selected)
    /** The text of the message being read (for tests and the skin). */
    fun convoText(): String = shownMsg?.body ?: ""
    /** The Messages entries in order; the ones a mode can hide (WhatsApp, Notices, Email) come last so hiding them leaves no gap. */
    private val messageIds: List<String> get() = listOf("texts", "write") + (if (waEnabled || waSetupAvail || waSetupActive) listOf("wa") else emptyList()) +
        (if (extraItems.any { it.pkg == NOTES_PKG }) listOf("notes") else emptyList()) + (if (extraItems.any { it.pkg == MAIL_PKG }) listOf("mail") else emptyList())
    private val messagesRows: List<String> get() = messageIds.map { when (it) {
        "texts" -> "Texts"; "write" -> "Write message"; "wa" -> "WhatsApp" + if (waLinked && waUnread > 0) " ($waUnread)" else ""
        "notes" -> "Notices"; else -> "Email" } }

    var writeTo = ""
        private set
    var writeText = ""
        private set
    var cursor = 0
        private set
    /** 0 is the To field, 1 the message, 2 the microphone button (only while [voiceOn]). */
    var writeField = 1
        private set
    /** True when speaking into a text field is possible on this phone (set by the activity); the microphone button shows only then. */
    var voiceOn = false
    /** 0 idle, 1 listening (key held), 2 sending the recording; and how loud it is (0 to 4). Set by the activity. */
    var voiceState = 0
    var voiceLevel = 0
    /** The microphone button shows only where speaking is allowed and never in a password field. */
    val voiceShown: Boolean get() = voiceOn && writeWifi == null
    /** Put dictated words into the message at the cursor and go back to the text. */
    fun voiceInsert(said: String) {
        val r = io.github.durkimat.phoneguard.voice.VoiceText.insert(writeText, cursor, said)
        commit(); writeText = r.first; cursor = r.second; lastDigit = -1; writeField = 1
    }
    private var writeMode = 0

    // ---- Predictive text (T9)
    /** The dictionary; null until it has loaded, and then the T9 modes are not offered. */
    var predictor: Predictor? = null
    /** The user's choice in Settings. */
    var predictiveOn = true
    /** Whether calls offer a speaker. Hidden on a phone with no loudspeaker. */
    var speakerShown = true
    private var seq = ""
    private var cands: List<String> = emptyList()
    private var candIdx = 0
    private var compStart = 0
    private var compLen = 0
    private val modes: List<String> get() =
        if (writeNumeric) listOf("123") else if (writePerson) listOf("Abc", "abc", "ABC", "123") else if (exactTyping) listOf("abc", "ABC", "123") // a password is typed exactly: no word prediction, no capital after a full stop
        else if (predictor != null && predictiveOn) listOf("T9 Abc", "T9 abc", "T9 ABC", "Abc", "abc", "ABC", "123") else listOf("Abc", "abc", "ABC", "123")
    /** The characters being typed as a word, which the skin underlines until the word is accepted. */
    val composingRange: IntRange? get() = if (seq.isEmpty()) null else compStart until (compStart + compLen)
    private val t9: Boolean get() = modeName.startsWith("T9")
    /** What the caller of [startWrite] named; no longer steers Back, which follows the way here. */
    private var writeBack = Screen.MESSAGES
    private var picking = false
    private var lastDigit = -1
    private var lastAt = 0L
    private var tapIdx = 0
    val modeName: String get() = modes[writeMode.coerceIn(0, modes.size - 1)]

    /** A short message shown over the screen until the next key ("Message sent"). */
    var notice: String? = null
        private set
    fun notify(text: String) { notice = text }
    fun clearNotice() { notice = null }

    /** Holds a running game where it is (the launcher is being hidden). */
    fun pauseGames() {
        if (snake.state == Snake.State.RUNNING) snake.toggle()
        if (shooter.state == Shooter.State.RUNNING) shooter.toggle()
    }

    fun goHome() { onPreviewStop(); shownPopup = null; box = null; screen = Screen.HOME; selected = 0; dialler = false; trail.clear(); clearSel(); positions.clear() }

    val title: String get() = when (screen) {
        Screen.SETTINGS -> "Settings"
        Screen.THEME -> "Theme"
        Screen.FONT -> "Font"
        Screen.MENUSTYLE -> "Menu style"
        Screen.APPEARANCE -> "Appearance"
        Screen.CHOICE -> Choices.title(choiceKey)
        Screen.CONTACTS -> "Contacts"
        Screen.CONTACT -> contact?.name ?: "Contact"
        Screen.MESSAGES -> "Messages"
        Screen.INBOX -> "Inbox"
        Screen.WHATSAPP -> "WhatsApp"
        Screen.THREAD, Screen.CHAT -> convo?.name ?: "Messages"
        Screen.WRITE -> "Write message"
        Screen.TYPING -> "Predictive text"
        Screen.WAPAIR -> "Link WhatsApp"
        Screen.WASET -> "WhatsApp"
        Screen.WASETUP -> "WhatsApp setup"
        Screen.WAREMOVE -> "Remove WhatsApp"
        Screen.WANAMES -> "Names in lists"
        Screen.APPS -> "Android Apps"
        Screen.GAMES -> "Classic Games"
        Screen.SNAKE -> "Snake"
        Screen.PAIRS -> "Pairs"
        Screen.SHOOTER -> "Blaster"
        Screen.SEEDS -> "Seeds"
        Screen.GAMEHELP -> gameNames[helpGame]
        Screen.WEATHER -> "Weather"
        Screen.BATTERY -> "Battery"
        Screen.ABOUT -> "About phone"
        Screen.MUSIC -> providerName(provider)
        Screen.LOCAL -> MY_MUSIC
        Screen.LOCALNAMES -> localKind.name.lowercase().replaceFirstChar { it.uppercase() }
        Screen.LOCALTRACKS -> localGroup.ifEmpty { "All songs" }
        Screen.LOCALMENU -> "Music options"
        Screen.HOMELIB -> homePath.lastOrNull()?.title ?: homeServer?.name ?: HOME_LIBRARY
        Screen.RADIO -> "Presets"
        Screen.RADIOMENU -> "Radio menu"
        Screen.SPOTIFYMENU -> "Spotify menu"
        Screen.RADIOBROWSE -> "Browse"
        Screen.CONNECTIONS -> "Connections"
        Screen.FIRSTRUN -> if (firstConfirm != null) "Are you sure?" else when (wizStep) { 0 -> "1 of 3: Wi-Fi"; 1 -> "2 of 3: Time, language"; else -> "3 of 3: Phone type" }
        Screen.DATA -> "Mobile data"
        Screen.DATAAPPS -> "Data by app"
        Screen.TIMEZONE -> "Time zone"
        Screen.LANGUAGE -> "Language"
        Screen.PHONETYPE -> "Phone type"
        Screen.OPENOPTS -> "Phone options"
        Screen.RADIORES -> radioResTitle
        Screen.LOOK -> "Look"
        Screen.SOUNDSET -> "Sound"
        Screen.THISPHONE -> "This phone"
        Screen.RUNNING -> "Running Apps"
        Screen.WIFI -> "Wi-Fi"
        Screen.WIFINET -> wifiSel?.ssid ?: "Wi-Fi"
        Screen.BT -> "Bluetooth"
        Screen.BTDEV -> btSel?.name ?: "Bluetooth"
        Screen.SOUNDTEST -> "Sound test"
        Screen.MUSICMENU -> "Music"
        Screen.PLAYLISTS -> if (spOfflineOnly) "Offline playlists" else "Playlists"
        Screen.WHEREPLACES -> "Navigate"
        Screen.WHEREDETAIL -> wherePlace?.name.orEmpty()
        Screen.WHEREJOURNEYS -> (if (whereFrom.isNotEmpty()) "From $whereFrom to " else "To ") + (wherePlace?.name ?: "")
        Screen.WHERELEGS -> whereJourney?.let { io.github.durkimat.phoneguard.where.Where.liveTag(it) } ?: "Walk"
        Screen.WHEREMAP -> "Map"
        Screen.CLOCK -> "Clock"
        Screen.ALARMS -> "Alarms"
        Screen.TIMER -> "Timer"
        Screen.STOPWATCH -> "Stopwatch"
        Screen.RING -> when (ringKind) { "timer" -> "Timer"; "ring" -> "Find my phone"; else -> "Alarm" }
        Screen.POWERMENU -> "Phone"
        Screen.EXTRAS -> "Extras"
        Screen.PHONEMENU -> "Phone"
        Screen.SPMARKS -> "Marks"
        Screen.KEYHELP -> "Keys help"
        Screen.DEVICES -> "Play on"
        Screen.SEARCHRES -> "Results"
        Screen.NOTES -> "Notifications"
        Screen.NOTE -> "Notification"
        Screen.CALC -> "Calculator"
        Screen.CALLLOG -> "Call log"
        Screen.DIAL -> "Call"
        Screen.CALLMENU -> "Options"
        Screen.OPTIONS -> optionsTitle
        Screen.CALL -> "Call"
        Screen.CALENDAR -> "Calendar"
        Screen.CALMENU, Screen.EVMENU -> "Options"
        Screen.CALMONTH -> Cal.monthName(calDay.monthValue) + " " + calDay.year
        Screen.EVENT -> "Event"
        Screen.FORM -> form?.title ?: "Edit"
        Screen.MAILBOX -> "Email"
        Screen.MAILLIST -> if (mailSentBox) "Sent" else "Inbox"
        Screen.MAILMSG -> "Message"
        Screen.MAILMENU -> "Options"
        else -> "Menu"
    }

    /** The two labels under the screen, which the two keys beneath it and D-pad Left/Right carry out. */
    val softKeys: Pair<String, String> get() = popup?.let { (if (it.isQuestion) "Select" else "OK") to (if (it.okOnly) "" else "Back") } ?: if (emojiBox != null) "Delete" to "Back" else when (screen) {
        Screen.HOME -> if (homeFocus >= 0) "Select" to "Back" else "Menu" to "Contacts"
        Screen.CALC -> "Equals" to "Clear"
        Screen.CALLLOG -> (if (dialler) "Contacts" else if (calls.isEmpty()) "" else "Options") to "Back"
        Screen.CONTACTS -> (if (dialler && !picking) "Dial" else if (picking) "Select" else "New") to "Back"
        Screen.SNAKE -> (when (snake.state) { Snake.State.READY -> "Start"; Snake.State.RUNNING -> "Pause"; Snake.State.PAUSED -> "Resume"; Snake.State.OVER -> "Again" }) to "Back"
        Screen.SHOOTER -> (when (shooter.state) { Shooter.State.READY -> "Start"; Shooter.State.RUNNING -> "Pause"; Shooter.State.PAUSED -> "Resume"; Shooter.State.OVER -> "Again" }) to "Back"
        Screen.PAIRS -> (if (pairs.won) "Again" else "Turn") to "Back"
        Screen.SEEDS -> (if (seeds.over) "Again" else "Sow") to "Back"
        Screen.GAMEHELP -> "Play" to "Back"
        Screen.WEATHER -> "" to "Back"
        Screen.BATTERY -> "" to "Back"
        Screen.ABOUT -> (if (about?.canCheck == true && about?.checking != true) "Check now" else "") to "Back"
        Screen.PLAYLISTS -> "Options" to "Back"
        Screen.LOCAL, Screen.LOCALNAMES -> "Options" to "Back"
        Screen.LOCALTRACKS -> (if (localSongs.isEmpty()) "" else "Delete") to "Back"
        Screen.LOCALMENU -> "Select" to "Back"
        Screen.HOMELIB -> (if (homeServer == null) (if (homeBusy) "" else "Look again") else if (homeItems.orEmpty().isEmpty()) "" else "Copy") to "Back"
        Screen.KEYHELP -> "" to "Back"
        Screen.MUSICMENU, Screen.SEARCHRES, Screen.DEVICES, Screen.RADIOMENU, Screen.SPOTIFYMENU, Screen.WHEREPLACES -> "Select" to "Back"
        Screen.WHEREDETAIL -> "Go" to "Back"
        Screen.WHEREJOURNEYS -> "Details" to "Back"
        Screen.WHERELEGS -> "Map" to "Back"
        Screen.WHEREMAP -> "" to "Back"
        Screen.CLOCK, Screen.ALARMS -> "Select" to "Back"
        Screen.TIMER -> (if (timer.running) "Pause" else if (timer.paused) "Resume" else "Start") to "Back"
        Screen.STOPWATCH -> (if (stopwatch.running) "Stop" else "Start") to "Back"
        Screen.RING -> when (ringKind) { "timer" -> "" to "Stop"; "ring" -> "Found it" to "Found it"; else -> "Snooze" to "Stop" }
        Screen.POWERMENU -> "Select" to "Back"
        Screen.RADIO -> "Options" to "Back"
        Screen.RADIORES -> "Play" to "Back"
        Screen.RADIOBROWSE, Screen.CONNECTIONS, Screen.PHONETYPE -> "Select" to "Back"
        Screen.FIRSTRUN -> "Select" to (if (firstConfirm != null) "Back" else if (wizStep > 0) "Back" else "")
        Screen.TIMEZONE, Screen.LANGUAGE -> "Select" to "Back"
        Screen.DATA -> "Select" to "Back"
        Screen.DATAAPPS -> "" to "Back"
        Screen.OPENOPTS -> "Change" to "Back"
        Screen.RUNNING -> (if (running.isEmpty()) "" else "Kill") to "Back"
        Screen.WIFI, Screen.WIFINET, Screen.BT, Screen.BTDEV -> "Select" to "Back"
        Screen.SOUNDTEST -> "Play" to "Back"
        Screen.MUSIC -> "Menu" to "Back"
        Screen.NOTES -> "Open" to "Back"
        Screen.NOTE -> "Open" to "Back"
        Screen.DIAL -> "Options" to (if (dialNumber.isEmpty()) "Back" else "Clear")
        Screen.CALLMENU -> "Select" to "Back"
        Screen.CALL -> when (call?.phase) {
            CallPhase.RINGING -> "Answer" to "Reject"
            CallPhase.DIALING -> (if (speakerShown) "Speaker" else "") to "End"
            CallPhase.ACTIVE -> "Options" to "End"
            else -> "" to ""
        }
        Screen.CALENDAR -> "Options" to "Back"
        Screen.CALMONTH -> "Open" to "Back"
        Screen.EVENT -> "Options" to "Back"
        Screen.MAILMSG -> "Options" to "Back"
        Screen.FORM -> (form?.primary ?: "Save") to "Back"
        Screen.INBOX -> "Open" to "Back"
        Screen.WHATSAPP -> (if (waLinked) "Open" else "Link") to "Back"
        Screen.WAPAIR -> (if (waLinked) "" else if (waCode != null) "New code" else "Get code") to (if (waCode != null || waLinked) "Back" else "Clear")
        Screen.THREAD -> (if (threadWa) "Reply" else "Options") to "Back"
        Screen.OPTIONS -> "Select" to "Back"
        Screen.CHAT -> (if (selected == 0) "Reply" else if (selected <= chatHead - 1) "Save" else "Read") to "Back"
        Screen.WRITE -> (if (writeField == 0) (if (writeTo.isEmpty()) "Contacts" else "Next") else if (writeField == 2) writeButton?.label.orEmpty() else if (writeHead != null) "Done" else "Send") to (if (writeField == 2) "Back" else "Clear") // on the button row the right key only goes back to the text
        else -> "Select" to "Back"
    }

    /** The lines of whichever list is showing. */
    val rows: List<String> get() = when (screen) {
        Screen.MENU -> if (crossMenu) crossLeaves.map { it.entry.label } else items.map { it.label }
        Screen.APPS -> apps.map { it.label }
        Screen.GAMES -> listOf("Snake", "Pairs", "Blaster", "Seeds")
        Screen.SNAKE, Screen.PAIRS, Screen.SHOOTER, Screen.SEEDS, Screen.GAMEHELP, Screen.WEATHER, Screen.BATTERY, Screen.ABOUT, Screen.NOTE, Screen.MUSIC -> emptyList()
        Screen.MUSICMENU -> musicMenuRows
        Screen.RADIO -> radioRows
        Screen.RADIOBROWSE -> radioBrowseRows
        Screen.CONNECTIONS -> connectionRows
        Screen.FIRSTRUN -> firstRunRows
        Screen.DATA -> dataRows
        Screen.DATAAPPS -> dataApps
        Screen.TIMEZONE -> Regional.zones.map { it.name + if (it.id == tzId) " *" else "" }
        Screen.LANGUAGE -> Regional.languages.map { it.name + if (it.id.equals(langTag, true)) " *" else "" }
        Screen.PHONETYPE -> phoneTypeRows
        Screen.OPENOPTS -> openOptRows
        Screen.RADIORES -> if (radioRes.isEmpty()) listOf(radioStatus.ifEmpty { "Nothing found" }) else radioRes.map { it.name }
        Screen.RADIOMENU -> radioMenuRows
        Screen.SPOTIFYMENU -> spotifyMenuRows
        Screen.LOCAL -> localRows
        Screen.LOCALNAMES -> library.names(localKind).ifEmpty { listOf(if (localKind == io.github.durkimat.phoneguard.core.MusicLibrary.Kind.PLAYLISTS) "No folders in Music" else "No songs") }
        Screen.LOCALTRACKS -> localSongs.map { it.title }.ifEmpty { listOf("No songs") }
        Screen.LOCALMENU -> localMenuRows
        Screen.HOMELIB -> homeRows
        Screen.RUNNING -> if (running.isEmpty()) listOf("Nothing running") else running.map { it.label + " (" + it.state + ")" }
        Screen.WIFI -> listOf("Wi-Fi: " + (if (wifiOn) "On" else "Off")) + (if (!wifiOn) emptyList() else if (wifiNets.isEmpty()) listOf("Searching...") else wifiNets.map { wifiLabel(it) })
        Screen.WIFINET -> wifiNetRows
        Screen.BT -> listOf("Bluetooth: " + (if (btOn) "On" else "Off")) + (if (!btOn) emptyList() else listOf("Search for devices") + btDevs.map { btLabel(it) })
        Screen.BTDEV -> btDevRows
        Screen.SOUNDTEST -> io.github.durkimat.phoneguard.SoundTest.routes
        Screen.PLAYLISTS -> spPlaylists.map { it.label }
        Screen.WHEREPLACES -> (if (whereRecent) listOf("Search for a place...") else emptyList()) + whereResults.map { io.github.durkimat.phoneguard.where.Where.placeRow(it) }
        Screen.WHEREDETAIL -> wherePlace?.let { io.github.durkimat.phoneguard.where.Where.detailLines(it) }.orEmpty()
        Screen.WHEREJOURNEYS -> whereRows.map { it.label }
        Screen.WHERELEGS -> whereLegs.map { io.github.durkimat.phoneguard.where.Where.legLine(it) }
        Screen.WHEREMAP -> emptyList()
        Screen.CLOCK -> clockRows
        Screen.ALARMS -> alarmRows
        Screen.TIMER, Screen.STOPWATCH, Screen.RING -> emptyList()
        Screen.POWERMENU -> listOf("Power off", "Restart")
        Screen.EXTRAS -> extrasMenu.map { it.label }
        Screen.PHONEMENU -> listOf("Call log", "Contacts", "Keys help")
        Screen.KEYHELP -> keyHelpLines
        Screen.SPMARKS -> listOf("↓ Downloaded", "… Downloading", "* Pinned", "# Download/remove", "* Pin/unpin")
        Screen.SEARCHRES -> spResults.map { it.label }
        Screen.DEVICES -> spDevices.map { (if (it.active) "> " else "  ") + it.name + (if (spIsThisPhone(it)) " (this phone)" else "") }
        Screen.NOTES -> notes.map { n -> n.app + ": " + (if (n.title.isNotEmpty()) n.title else n.text) } + (if (notes.isEmpty()) emptyList() else listOf("Clear all"))
        Screen.SETTINGS, Screen.LOOK, Screen.SOUNDSET, Screen.THISPHONE -> groupRows(screen)
        Screen.THEME -> Themes.all.map { it.name + if (it.id == theme) " *" else "" }
        Screen.FONT -> Fonts.all.map { it.name + if (it.id == font) " *" else "" }
        Screen.MENUSTYLE -> MenuStyles.all.map { it.name + if (it.id == menuStyle) " *" else "" }
        Screen.APPEARANCE -> appearanceKeys.map { if (it == "preset") "Presets" else Choices.title(it) + ": " + Choices.valueName(style, it) }
        Screen.CHOICE -> choiceOpts.map { it.name + if (it.id == choiceCurrent) " *" else "" }
        Screen.CONTACTS -> contacts.map { it.name }
        Screen.CONTACT -> (contact?.numbers ?: emptyList()).map { "Call $it" } + "Message" + (if (contact?.fixed == true) emptyList() else listOf("Edit", "Delete")) + listOfNotNull(contact?.takeIf { it.numbers.isNotEmpty() }?.let { speedRow(it) })
        Screen.CALLLOG -> calls.map { (when (it.type) { 2 -> "> "; 3 -> "! "; else -> "< " }) + it.name }
        Screen.CALC, Screen.DIAL, Screen.CALL, Screen.WAPAIR -> emptyList()
        Screen.CALLMENU -> (if (speakerShown) listOf(if (call?.speaker == true) "Speaker off" else "Speaker on") else emptyList()) + (if (call?.muted == true) "Unmute" else "Mute")
        Screen.WASET -> waSetRows().map { waSetLabel(it) }
        Screen.WASETUP -> waSetupRows()
        Screen.WAREMOVE -> waRemoveRows()
        Screen.WANAMES -> NameStyle.all.map { it.second + if (it.first == waNameStyle) " *" else "" }
        Screen.TYPING -> listOf("On" + if (predictiveOn) " *" else "", "Off" + if (!predictiveOn) " *" else "", "Forget learned words")
        Screen.MESSAGES -> messagesRows
        Screen.INBOX -> convos.map { (if (it.msgs.lastOrNull()?.failed == true) "! " else if (it.unread > 0) "* " else "") + it.name }
        Screen.WHATSAPP -> waLead() + (if (!waLinked) listOf("Link account") else waConvos.map { (if (it.unread > 0) "* " else "") + it.name }) + "WhatsApp options"
        // the messages of the open chat, newest first, behind a "Reply" entry; each is a one-line preview
        Screen.CHAT -> listOf(if (convo?.group.isNullOrEmpty()) "Reply" else "Reply to all") + (if (chatHead > 1) listOf("Save number") else emptyList()) + (convo?.msgs ?: emptyList()).asReversed().map {
            val who = if (!it.mine && it.sender.isNotBlank()) NameStyle.short(it.sender, waNameStyle) + ": " else ""
            (if (it.failed) "! Not sent: " else if (it.mine) "> " else "< ") + who + (if (it.deleted) "(deleted)" else it.body.lineSequence().firstOrNull().orEmpty())
        } + (if (chatTail > 0) listOf("Delete chat") else emptyList())
        Screen.CALENDAR -> agenda.map { Cal.agendaRow(it, today, zone) }.ifEmpty { listOf("No events") }
        Screen.CALMENU -> listOf("Add event", "Month view", "Go to today", "Keys help")
        Screen.EVMENU -> evMenuRows
        Screen.FORM -> form?.rowsOf?.invoke()?.map { it.text } ?: emptyList()
        Screen.CALMONTH, Screen.EVENT, Screen.MAILMSG -> emptyList()
        Screen.MAILBOX -> mailBoxRows
        Screen.MAILLIST -> mailList.map { (if (it.unread && !mailSentBox) "* " else "") + (if (mailSentBox) it.to.ifBlank { it.from } else it.from).let { n -> if (n.length > 12) n.take(11) + "." else n } + ": " + it.subject }.ifEmpty { listOf(mailStatus.ifBlank { "No mail" }) }
        Screen.MAILMENU -> mailMenuRows
        Screen.OPTIONS -> options.map { it.first }
        Screen.THREAD, Screen.WRITE, Screen.HOME -> emptyList()
    }

    /** `digit` is only used with [Key.DIGIT]. */
    fun onKey(key: Key, digit: Int = -1, nowMs: Long = System.currentTimeMillis()): Action {
        notice = null
        val means = Arrows.translate(key, arrowRole) ?: return Action.None
        popup?.let { return popupKey(it, means) }
        return dispatch(means, digit, nowMs).also { keepDraft(it) }
    }

    /** A half-written text is kept for the person it was to ("new" before there is one), until it is sent or rubbed out. */
    var drafts: Map<String, String> = emptyMap()
    var onDraft: (String, String) -> Unit = { _, _ -> }
    private fun draftKey() = (if (writeWa) "wa:" else "") + writeTo.ifEmpty { "new" }
    private val writingMessage get() = writeHead == null && !writeSearch && writeWifi == null && !writeExact && !writeNumeric && !writePerson
    private fun setDraft(key: String, text: String) {
        if (drafts[key].orEmpty() == text) return
        drafts = if (text.isEmpty()) drafts - key else drafts + (key to text)
        onDraft(key, text)
    }
    /** A text the phone would not even take is put back as a draft, so the words are not lost. */
    fun putBack(to: String, words: String) = setDraft(to, words)
    private fun keepDraft(done: Action) {
        if (done is Action.Send || done is Action.SendWa || done is Action.SendMms) { setDraft(draftKey(), ""); setDraft("new", ""); return }
        if (screen != Screen.WRITE || !writingMessage || writeField != 1) return
        setDraft(draftKey(), writeText)
        if (writeTo.isNotEmpty()) setDraft("new", "")
    }

    private var shownPopup: Popup? = null
    private var popupOn: Screen? = null
    /** The message or question over the screen. It belongs to the screen it was asked on: a call or an alarm covers it. */
    val popup: Popup? get() = shownPopup.takeIf { screen == popupOn }
    var popupSel = 0
        private set
    private fun ask(title: String, body: String, safe: String, yes: String, onYes: () -> Action): Action {
        shownPopup = Popup(title, body, listOf(safe, yes), onYes); popupOn = screen; popupSel = 0; return Action.Redraw
    }
    private fun message(title: String, body: String, onOk: () -> Action = { Action.Redraw }): Action {
        shownPopup = Popup(title, body, emptyList(), onOk); popupOn = screen; popupSel = 0; return Action.Redraw
    }
    /** A message from the parent's phone, over whatever screen is up: it stays until OK (see [canShowIncoming]). */
    fun showIncoming(title: String, body: String) {
        shownPopup = Popup(title, body, emptyList(), { Action.Redraw }, okOnly = true); popupOn = screen; popupSel = 0
    }
    /** Whether an incoming message may go up now: not over a call, a ringing alarm or find-my-phone, or the power menu, which take the keys. */
    val canShowIncoming: Boolean get() = popup == null && screen != Screen.CALL && screen != Screen.RING && screen != Screen.POWERMENU
    private fun popupKey(p: Popup, key: Key): Action = when (key) {
        Key.UP, Key.DOWN -> if (p.isQuestion) { popupSel = 1 - popupSel; Action.Redraw } else Action.None
        Key.OK, Key.SOFT_LEFT -> { shownPopup = null; if (!p.isQuestion || popupSel == 1) p.onChoose() else Action.Redraw }
        Key.SOFT_RIGHT -> if (p.okOnly) Action.None else { shownPopup = null; Action.Redraw } // Back is always the safe way out
        Key.END -> if (p.okOnly) Action.None else { shownPopup = null; goHome(); Action.Redraw }
        else -> Action.None
    }

    private var box: io.github.durkimat.phoneguard.picker.EmojiBox? = null
    /** The emoji box over the write screen, while it is open. */
    val emojiBox: io.github.durkimat.phoneguard.picker.EmojiBox? get() = box.takeIf { screen == Screen.WRITE }
    /** The emoji groups as they are now, the things used lately first (the activity knows those). */
    var emojiSource: () -> List<io.github.durkimat.phoneguard.picker.PickGroup> = { io.github.durkimat.phoneguard.picker.PickerModel.emojiGroups(emptyList()) }

    private fun emojiKey(b: io.github.durkimat.phoneguard.picker.EmojiBox, key: Key, digit: Int): Action {
        val way = when { key != Key.DIGIT -> key; digit == 2 -> Key.UP; digit == 8 -> Key.DOWN; digit == 4 -> Key.LEFT; digit == 6 -> Key.RIGHT; digit == 5 -> Key.OK; else -> key }
        return when (way) {
            Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT -> { b.move(way); Action.Redraw }
            Key.STAR, Key.POUND -> { b.changeGroup(if (way == Key.STAR) -1 else 1); Action.Redraw }
            Key.OK -> b.current?.let { insertEmoji(it.value); Action.EmojiUsed(it.id) } ?: Action.None // it stays open for another
            Key.SOFT_LEFT -> { // delete what is before the cursor
                if (cursor > 0) { val from = Graphemes.previous(writeText, cursor); writeText = writeText.removeRange(from, cursor); cursor = from; lastDigit = -1 }
                Action.Redraw
            }
            Key.SOFT_RIGHT -> { box = null; Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private var keyHelpLines: List<String> = emptyList()
    /** Whether holding 0 here opens the keys help (not where 0 is typed, nor in a call or a game). */
    val keysHelpOnHold: Boolean get() = screen !in KeyHelp.noHold

    /** Opens the help for the keys of [about]: the screen showing, or the one an Options menu was opened from. */
    fun openKeysHelp(about: Screen = screen): Action {
        val role = if (about == screen) arrowRole else if (about == Screen.MUSIC || about == Screen.CALMONTH) ArrowRole.OWN else ArrowRole.LIST
        keyHelpLines = KeyHelp.lines(about, role, provider == Provider.RADIO, radioMode == "any")
        enter(Screen.KEYHELP); return Action.Redraw
    }

    /** What Left and Right on the D-pad mean on the screen that is showing. */
    val arrowRole: ArrowRole get() = if (popup != null) ArrowRole.BACK_ONLY else when (screen) {
        Screen.SNAKE, Screen.PAIRS, Screen.SHOOTER, Screen.SEEDS, Screen.MUSIC, Screen.CALMONTH, Screen.WHEREMAP, Screen.TIMER, Screen.FORM -> ArrowRole.OWN
        Screen.WRITE -> ArrowRole.OWN
        Screen.HOME -> if (homeFocus >= 0) ArrowRole.OWN else ArrowRole.NONE // between the symbols once one is chosen; nothing on a plain Home
        Screen.CALL, Screen.RING -> ArrowRole.NONE
        // Left goes back wherever nothing typed would be lost; once there is a number or a sum, a sideways press does nothing
        Screen.DIAL -> if (dialNumber.isEmpty()) ArrowRole.BACK_ONLY else ArrowRole.NONE
        Screen.WAPAIR -> if (waPairNumber.isEmpty() || waCode != null) ArrowRole.BACK_ONLY else ArrowRole.NONE
        Screen.CALC -> if (calc.isEmpty) ArrowRole.BACK_ONLY else ArrowRole.NONE
        Screen.STOPWATCH -> ArrowRole.BACK_ONLY // it keeps running
        Screen.NOTE, Screen.WEATHER, Screen.BATTERY, Screen.ABOUT, Screen.THREAD, Screen.EVENT, Screen.MAILMSG, Screen.GAMEHELP, Screen.DATAAPPS, Screen.SPMARKS, Screen.KEYHELP -> ArrowRole.BACK_ONLY
        // here "open" would place a call or switch the phone off: never by a sideways slip
        Screen.CALLLOG, Screen.CONTACT, Screen.POWERMENU, Screen.WAREMOVE -> ArrowRole.BACK_ONLY
        else -> when {
            layout == Layout.GRID || layout == Layout.CARDS || layout == Layout.CROSS -> ArrowRole.OWN
            // an "are you sure" is chosen with OK or the left key, never by a sideways slip
            inConfirm() -> ArrowRole.BACK_ONLY
            else -> ArrowRole.LIST
        }
    }

    /** The lists whose numbered entries are chosen by pressing that number, like a Nokia menu. */
    private val numbered = setOf(Screen.EXTRAS, Screen.PHONEMENU, Screen.POWERMENU, Screen.CLOCK, Screen.ALARMS, Screen.SETTINGS, Screen.THEME, Screen.FONT, Screen.MENUSTYLE, Screen.APPEARANCE, Screen.CHOICE, Screen.TYPING, Screen.INBOX, Screen.WHATSAPP, Screen.WASET, Screen.WASETUP, Screen.WAREMOVE, Screen.WANAMES, Screen.CHAT, Screen.CONTACTS, Screen.CONTACT, Screen.CALLLOG, Screen.CALLMENU, Screen.APPS, Screen.GAMES, Screen.MUSICMENU, Screen.LOCAL, Screen.LOCALNAMES, Screen.LOCALMENU, Screen.HOMELIB, Screen.PLAYLISTS, Screen.SEARCHRES, Screen.DEVICES, Screen.SOUNDTEST, Screen.RUNNING, Screen.WIFI, Screen.WIFINET, Screen.BT, Screen.BTDEV, Screen.RADIO, Screen.RADIOMENU, Screen.SPOTIFYMENU, Screen.RADIOBROWSE, Screen.RADIORES, Screen.CONNECTIONS, Screen.CALENDAR, Screen.CALMENU, Screen.EVMENU, Screen.FORM, Screen.MAILBOX, Screen.MAILLIST, Screen.MAILMENU, Screen.FIRSTRUN, Screen.PHONETYPE, Screen.OPENOPTS, Screen.TIMEZONE, Screen.LANGUAGE, Screen.DATA, Screen.LOOK, Screen.SOUNDSET, Screen.THISPHONE, Screen.POWERMENU, Screen.EXTRAS, Screen.PHONEMENU, Screen.SPMARKS, Screen.OPTIONS)

    private fun dispatch(key: Key, digit: Int, nowMs: Long): Action {
        // peek cards, in the main menu and the menus behind it: the arrows move from card to card, stopping at each end
        if (layout == Layout.CARDS && (key == Key.UP || key == Key.DOWN || key == Key.LEFT || key == Key.RIGHT)) {
            selected = (selected + if (key == Key.UP || key == Key.LEFT) -1 else 1).coerceIn(0, (rows.size - 1).coerceAtLeast(0)); return Action.Redraw
        }
        if (key == Key.DIGIT && screen in numbered && !inConfirm() && digit in 1..minOf(9, rows.size)) { selected = digit - 1; return route(Key.OK, -1, nowMs) }
        return route(key, digit, nowMs)
    }

    private fun route(key: Key, digit: Int, nowMs: Long): Action = when (screen) {
        Screen.HOME -> home(key, digit)
        Screen.MENU -> menu(key, digit)
        Screen.APPS -> appList(key)
        Screen.GAMES -> gameList(key)
        Screen.GAMEHELP -> gameHelp(key, digit)
        Screen.WEATHER -> weatherKey(key)
        Screen.BATTERY -> batteryKey(key)
        Screen.ABOUT -> aboutKey(key)
        Screen.MUSIC -> musicKey(key, digit)
        Screen.MUSICMENU -> musicMenuKey(key)
        Screen.RADIO -> radioKey(key)
        Screen.RADIOBROWSE -> radioBrowseKey(key)
        Screen.CONNECTIONS -> connectionsKey(key)
        Screen.FIRSTRUN -> firstRunKey(key)
        Screen.DATA -> dataKey(key)
        Screen.DATAAPPS -> move(key, dataApps.size) ?: when (key) { Key.OK, Key.SOFT_LEFT, Key.SOFT_RIGHT -> { leave(); Action.Redraw }; Key.END -> { goHome(); Action.Redraw }; else -> Action.None }
        Screen.TIMEZONE -> pickKey(key, Regional.zones.size) { tzId = Regional.zones[it].id; Action.SetTimeZone(tzId) }
        Screen.LANGUAGE -> pickKey(key, Regional.languages.size) { langTag = Regional.languages[it].id; Action.SetLanguage(langTag) }
        Screen.PHONETYPE -> phoneTypeKey(key)
        Screen.OPENOPTS -> openOptsKey(key)
        Screen.RADIORES -> radioResKey(key)
        Screen.RADIOMENU -> radioMenuKey(key)
        Screen.SPOTIFYMENU -> spotifyMenuKey(key)
        Screen.LOCAL -> localKey(key)
        Screen.LOCALNAMES -> localNamesKey(key)
        Screen.LOCALTRACKS -> localTracksKey(key)
        Screen.LOCALMENU -> localMenuKey(key)
        Screen.HOMELIB -> homeKey(key)
        Screen.RUNNING -> runningKey(key)
        Screen.WIFI -> wifiKey(key)
        Screen.WIFINET -> wifiNetKey(key)
        Screen.BT -> btKey(key)
        Screen.BTDEV -> btDevKey(key)
        Screen.SOUNDTEST -> soundTestKey(key)
        Screen.PLAYLISTS, Screen.SEARCHRES, Screen.DEVICES -> spListKey(key)
        Screen.WHEREPLACES, Screen.WHEREDETAIL, Screen.WHEREJOURNEYS, Screen.WHERELEGS, Screen.WHEREMAP -> whereKey(key, digit)
        Screen.NOTES -> notesKey(key)
        Screen.NOTE -> noteDetailKey(key, digit)
        Screen.SNAKE -> snakeKey(key, digit)
        Screen.PAIRS -> pairsKey(key, digit)
        Screen.SHOOTER -> shooterKey(key, digit)
        Screen.SEEDS -> seedsKey(key, digit)
        Screen.SETTINGS, Screen.LOOK, Screen.SOUNDSET, Screen.THISPHONE -> settings(key, digit)
        Screen.THEME -> themes(key, digit)
        Screen.APPEARANCE -> appearance(key)
        Screen.CHOICE -> choice(key)
        Screen.FONT -> fonts(key, digit)
        Screen.MENUSTYLE -> menuStyles(key, digit)
        Screen.CONTACTS -> contactList(key, digit)
        Screen.CONTACT -> contactDetail(key, digit)
        Screen.MESSAGES -> messagesMenu(key, digit)
        Screen.INBOX -> inbox(key, digit)
        Screen.WHATSAPP -> whatsapp(key, digit)
        Screen.WAPAIR -> waPair(key, digit)
        Screen.WANAMES -> waNames(key, digit)
        Screen.WASET -> waSettings(key, digit)
        Screen.WASETUP -> waSetup(key, digit)
        Screen.WAREMOVE -> waRemove(key, digit)
        Screen.THREAD -> thread(key, digit)
        Screen.OPTIONS -> optionsKey(key)
        Screen.CHAT -> chat(key, digit)
        Screen.WRITE -> write(key, digit, nowMs)
        Screen.TYPING -> typing(key, digit)
        Screen.CALC -> calculator(key, digit)
        Screen.CALLLOG -> callLog(key, digit)
        Screen.DIAL -> dial(key, digit)
        Screen.CALL -> callScreen(key, digit)
        Screen.CALLMENU -> callMenu(key, digit)
        Screen.CALENDAR -> calendarKey(key)
        Screen.CALMENU -> calMenuKey(key)
        Screen.CALMONTH -> calMonthKey(key, digit)
        Screen.EVENT -> eventKey(key)
        Screen.EVMENU -> evMenuKey(key)
        Screen.FORM -> formKey(key)
        Screen.CLOCK -> clockKey(key)
        Screen.ALARMS -> alarmsKey(key)
        Screen.TIMER -> timerKey(key, digit, nowMs)
        Screen.STOPWATCH -> stopwatchKey(key, nowMs)
        Screen.RING -> ringKey(key)
        Screen.POWERMENU -> powerMenuKey(key, digit)
        Screen.EXTRAS -> extrasKey(key)
        Screen.PHONEMENU -> phoneMenuKey(key)
        Screen.KEYHELP -> when (key) { // [selected] is the first line shown: it scrolls, and stops at each end
            Key.UP, Key.DOWN -> { selected = (selected + if (key == Key.UP) -1 else 1).coerceIn(0, (keyHelpLines.size - KEYHELP_LINES).coerceAtLeast(0)); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            Key.OK, Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            else -> Action.None
        }
        Screen.SPMARKS -> move(key, 5) ?: when (key) { Key.END -> { goHome(); Action.Redraw }; Key.OK, Key.SOFT_LEFT, Key.SOFT_RIGHT -> { leave(); Action.Redraw }; else -> Action.None }
        Screen.MAILBOX -> mailBoxKey(key)
        Screen.MAILLIST -> mailListKey(key)
        Screen.MAILMSG -> mailMsgKey(key)
        Screen.MAILMENU -> mailMenuKey(key)
    }

    private fun callScreen(key: Key, digit: Int): Action {
        val c = call ?: return Action.None
        return when (c.phase) {
            CallPhase.RINGING -> when (key) {
                Key.OK, Key.SOFT_LEFT, Key.CALL -> Action.Answer
                Key.SOFT_RIGHT, Key.END -> Action.Reject
                Key.STAR -> Action.SilenceRing
                else -> Action.None
            }
            CallPhase.DIALING -> when (key) {
                Key.SOFT_LEFT -> if (speakerShown) Action.ToggleSpeaker else Action.None
                Key.SOFT_RIGHT, Key.END, Key.OK -> Action.EndCall
                else -> Action.None
            }
            CallPhase.ACTIVE -> when (key) {
                Key.OK, Key.SOFT_LEFT -> { screen = Screen.CALLMENU; selected = 0; Action.Redraw }
                Key.SOFT_RIGHT, Key.END -> Action.EndCall
                Key.DIGIT -> if (digit in 0..9) Action.Dtmf('0' + digit) else Action.None
                Key.STAR -> Action.Dtmf('*')
                Key.POUND -> Action.Dtmf('#')
                Key.UP -> Action.CallVolume(1)
                Key.DOWN -> Action.CallVolume(-1)
                else -> Action.None
            }
            CallPhase.ENDED -> Action.CloseCall
        }
    }

    private fun callMenu(key: Key, digit: Int): Action = move(key, rows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> { val a = if (speakerShown && selected == 0) Action.ToggleSpeaker else Action.ToggleMute; screen = Screen.CALL; a }
        Key.SOFT_RIGHT -> { screen = Screen.CALL; Action.Redraw }
        Key.END -> Action.EndCall
        else -> Action.None
    }

    private fun dial(key: Key, digit: Int): Action {
        when (key) {
            Key.DIGIT -> if (digit in 0..9 && dialNumber.length < 24) dialNumber += digit
            Key.STAR -> when { dialNumber.endsWith("*") -> dialNumber = dialNumber.dropLast(1) + "+"; dialNumber.endsWith("+") -> dialNumber = dialNumber.dropLast(1) + "*"; dialNumber.length < 24 -> dialNumber += "*" }
            Key.POUND -> if (dialNumber.length < 24) dialNumber += "#"
            Key.OK -> return if (dialNumber.isEmpty()) Action.None else Action.PlaceCall(dialNumber)
            Key.CALL -> return if (dialNumber.isEmpty()) openCallLog(Screen.DIAL) else Action.PlaceCall(dialNumber) // the dial key twice: straight to the calls
            Key.SOFT_LEFT -> { enter(Screen.PHONEMENU); return Action.Redraw } // the options of the Phone screen: Call log, Contacts
            Key.SOFT_RIGHT -> return if (dialNumber.isEmpty()) exitDialler() else { dialNumber = dialNumber.dropLast(1); Action.Redraw }
            Key.END -> { dialNumber = ""; goHome() }
            else -> return Action.None
        }
        return Action.Redraw
    }

    /** Back out of the dialler (pad, calls or contacts) to where it was opened from. */
    private fun exitDialler(): Action {
        dialler = false
        leave()
        dialNumber = ""
        return Action.Redraw
    }

    /** From the dial pad this is a sideways step inside the dialler; from anywhere else it opens on top of where you are. */
    private fun openCallLog(from: Screen): Action {
        dialler = from == Screen.DIAL
        goTo(Screen.CALLLOG)
        return Action.Redraw
    }

    private fun callLog(key: Key, digit: Int): Action = move(key, calls.size) ?: when (key) {
        Key.SOFT_LEFT -> if (dialler) openContacts(Screen.DIAL) else calls.getOrNull(selected)?.let { callOptions(it) } ?: Action.None
        Key.OK, Key.CALL -> calls.getOrNull(selected)?.let { Action.Call(it.number) } ?: Action.None
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun calculator(key: Key, digit: Int): Action {
        when (key) {
            Key.DIGIT -> calc.digit(digit)
            Key.POUND -> calc.point()
            Key.STAR -> calc.cycleOperator()
            Key.UP -> calc.operator('+')
            Key.DOWN -> calc.operator('-')
            Key.OK, Key.SOFT_LEFT -> calc.equals()
            Key.SOFT_RIGHT -> if (!calc.clear()) leave()
            Key.END -> { calc.allClear(); goHome() }
            else -> return Action.None
        }
        return Action.Redraw
    }

    private fun typing(key: Key, digit: Int): Action = move(key, 3) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> if (selected == 2) { leave(); Action.ForgetWords } else { predictiveOn = selected == 0; writeMode = 0; leave(); Action.SavePredictive(predictiveOn) }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    // ---- Messages

    private fun openMessages(): Action { enter(Screen.MESSAGES); return Action.Redraw }

    private fun messagesMenu(key: Key, digit: Int): Action = move(key, messagesRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> messageEntry(selected)
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        Key.DIGIT -> if (digit in 1..messagesRows.size) { selected = digit - 1; messageEntry(digit - 1) } else Action.None
        else -> Action.None
    }

    /** Row 0 is the SMS inbox; with WhatsApp linked row 1 is WhatsApp and the last row writes a text. */
    private fun messageEntry(row: Int): Action = when (messageIds.getOrNull(row)) {
        "texts" -> { enter(Screen.INBOX); Action.Redraw }
        "wa" -> { enter(Screen.WHATSAPP); threadWa = true; if (waLinked) Action.WaOpen else Action.Redraw }
        "notes" -> open(extraItems.firstOrNull { it.pkg == NOTES_PKG })
        "mail" -> open(extraItems.firstOrNull { it.pkg == MAIL_PKG })
        "write" -> { threadWa = false; startWrite("", Screen.MESSAGES, wa = false) }
        else -> Action.None
    }

    private fun startPair(): Action { waPairNumber = ""; waCode = null; enter(Screen.WAPAIR); return Action.Redraw }

    private fun waNames(key: Key, digit: Int): Action = move(key, NameStyle.all.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> { waNameStyle = NameStyle.all[selected].first; leave(); Action.SaveNameStyle(waNameStyle) }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun waSetRows(): List<String> = (if (waSetupAvail || waSetupActive) listOf("setup") else emptyList()) + (if (waLinked) listOf("resync", "names", "unlink") else listOf("link")) + (if (waSim && (waLinked || waOfficial)) listOf("remove") else emptyList())
    private fun waSetLabel(id: String) = when (id) {
        "setup" -> if (waSetupActive) "Setup (running)" else "Set up WhatsApp"
        "resync" -> "Re-sync names and messages"; "names" -> "Names in lists"; "unlink" -> "Unlink account"; "remove" -> "Remove WhatsApp..."; else -> "Link account"
    }

    /** The setup window's steps. Not started: one row. Running: open the official app to register, link this phone to it, then Done. */
    private fun waSetupRows(): List<String> =
        if (!waSetupActive) listOf("Start setup (30 minutes)")
        else listOf(if (waOfficial) "1. Open WhatsApp and register" else "1. WhatsApp is not installed yet", "2. Link this phone to it" + if (waLinked) " (done)" else "", "3. Done")

    private fun waSetup(key: Key, digit: Int): Action = move(key, waSetupRows().size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when {
            !waSetupActive -> Action.SetupStart
            selected == 0 -> if (waOfficial) Action.SetupOpenOfficial else message("WhatsApp", "Ask your parent to have WhatsApp installed, using the companion.")
            selected == 1 -> if (waLinked) { notice = "Already linked"; Action.Redraw } else { waPairNumber = waSimNumber.filter { it.isDigit() }.take(15); waCode = null; enter(Screen.WAPAIR); Action.Redraw }
            else -> { leave(); Action.SetupEnd }
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** Remove WhatsApp (SIM method): unlink this phone, delete the account inside WhatsApp (a person does that; needs a setup window), then uninstall the app. */
    private fun waRemoveRows(): List<String> = listOf(
        "1. Unlink this phone" + if (!waLinked) " (done)" else "",
        if (!waOfficial) "2. Delete account (WhatsApp is not on the phone)" else if (waSetupActive) "2. Delete account in WhatsApp" else "2. Delete account (needs setup allowed)",
        if (waOfficial) "3. Uninstall WhatsApp" else "3. Uninstall (done)",
    )

    private fun waRemove(key: Key, digit: Int): Action = move(key, waRemoveRows().size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (selected) {
            0 -> if (waLinked) { notice = "Unlinking..."; Action.UnlinkWa } else { notice = "Already unlinked"; Action.Redraw }
            1 -> if (waOfficial && waSetupActive) message("WhatsApp", "In WhatsApp, choose Settings, then Account, then Delete account.") { Action.SetupOpenOfficial } else { notice = if (waOfficial) "Ask the companion to allow setup, then Start it" else "Nothing to delete"; Action.Redraw }
            else -> if (waOfficial) { notice = "Uninstalling..."; Action.UninstallOfficial } else { notice = "Already removed"; Action.Redraw }
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun waSettings(key: Key, digit: Int): Action = move(key, waSetRows().size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (waSetRows().getOrNull(selected)) {
            "setup" -> { enter(Screen.WASETUP); Action.Redraw }
            "link" -> startPair()
            "resync" -> { notice = "Re-syncing..."; Action.ResyncWa }
            "names" -> { enter(Screen.WANAMES, NameStyle.all.indexOfFirst { it.first == waNameStyle }.coerceAtLeast(0)); Action.Redraw }
            "unlink" -> { leave(); Action.UnlinkWa }
            "remove" -> { enter(Screen.WAREMOVE); Action.Redraw }
            else -> Action.None
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun waPair(key: Key, digit: Int): Action {
        val done = waCode != null || waLinked
        return when (key) {
            Key.DIGIT -> if (!done && waPairNumber.length < 15 && digit in 0..9) { waPairNumber += digit; Action.Redraw } else Action.None
            // with a code showing, the left key asks for a fresh one (the old one may have run out)
            Key.OK, Key.SOFT_LEFT -> if (!waLinked && waPairNumber.length >= 9) Action.PairWa(waPairNumber) else Action.None
            Key.SOFT_RIGHT -> when {
                done -> { leave(); Action.Redraw }
                waPairNumber.isNotEmpty() -> { waPairNumber = waPairNumber.dropLast(1); Action.Redraw }
                else -> { leave(); Action.Redraw }
            }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    /** A "Set up WhatsApp" row leads the WhatsApp list while the companion allows the SIM-method setup (or it is running). */
    private fun waLead(): List<String> = if (waSetupAvail || waSetupActive) listOf("Set up WhatsApp") else emptyList()

    private fun whatsapp(key: Key, digit: Int): Action = move(key, waLead().size + (if (waLinked) waConvos.size else 1) + 1) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> if (selected == waLead().size + (if (waLinked) waConvos.size else 1)) { enter(Screen.WASET); Action.Redraw } else if (waLead().isNotEmpty() && selected == 0) { enter(Screen.WASETUP); Action.Redraw } else if (!waLinked) startPair() else waConvos.getOrNull(selected - waLead().size)?.let { convo = it; threadWa = true; goTo(Screen.CHAT, if (it.msgs.isEmpty()) 0 else chatHead); scroll = 0; Action.WaRead(it.address) } ?: Action.None
        Key.SOFT_RIGHT -> { threadWa = false; leave(); Action.Redraw }
        Key.END -> { threadWa = false; goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    private fun inbox(key: Key, digit: Int): Action = move(key, convos.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> convos.getOrNull(selected)?.let { convo = it; threadWa = false; goTo(Screen.CHAT, if (it.msgs.isEmpty()) 0 else chatHead); scroll = 0; if (it.unread > 0) Action.SmsRead(it.id) else Action.Redraw } ?: Action.None
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> convos.getOrNull(selected)?.let { Action.Call(it.address) } ?: Action.CallKey
        else -> Action.None
    }

    /** The open chat as a list: "Reply" first, then every kept message newest first; choosing one reads it in full. */
    private fun chat(key: Key, digit: Int): Action {
        val c = convo ?: run { goHome(); return Action.Redraw }
        val head = chatHead
        val rows = c.msgs.size + head + chatTail
        return move(key, rows) ?: when (key) {
            Key.OK, Key.SOFT_LEFT ->
                if (selected == 0) reply(c, Screen.CHAT)
                else if (chatTail > 0 && selected == rows - 1) ask("Delete chat?", "All messages with ${c.name} go from this phone.", "No, keep it", "Yes, delete it") {
                    convos = convos.filter { it.id != c.id }; leaveTo(Screen.INBOX, 0); notice = "Deleted"; Action.DeleteMessages(c.id, c.msgs, true)
                }
                else if (selected < head) { openForm(contactForm(null, ContactRules.cleanNumber(c.address))); Action.Redraw }
                else { val idx = c.msgs.size - 1 - (selected - head); goTo(Screen.THREAD, idx.coerceIn(0, c.msgs.size - 1)); scroll = 0; Action.Redraw }
            Key.SOFT_RIGHT -> {
                leave()
                // the lists re-order as chats are read: land on this chat's row, wherever it is now
                if (screen == Screen.WHATSAPP) selected = waConvos.indexOfFirst { it.address == c.address }.coerceAtLeast(0)
                if (screen == Screen.INBOX) selected = convos.indexOfFirst { it.id == c.id }.coerceAtLeast(0)
                Action.Redraw
            }
            Key.CALL -> Action.Call(c.address)
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun thread(key: Key, digit: Int): Action {
        val c = convo ?: run { goHome(); return Action.Redraw }
        val msg = c.msgs.getOrNull(selected)
        val lines = msg?.let { messageLines(it).size } ?: 0
        return when (key) {
            Key.DOWN -> when {
                scroll + pageLines < lines -> { scroll += pageLines; Action.Redraw }
                selected < c.msgs.size - 1 -> { selected++; scroll = 0; Action.Redraw }
                else -> Action.None
            }
            Key.UP -> when {
                scroll > 0 -> { scroll = (scroll - pageLines).coerceAtLeast(0); Action.Redraw }
                selected > 0 -> { selected--; scroll = 0; Action.Redraw }
                else -> Action.None
            }
            Key.OK -> msg?.let { openPicture(c, it) } ?: reply(c, Screen.THREAD)
            Key.SOFT_LEFT -> if (threadWa || msg == null) reply(c, Screen.THREAD)
                else openOptions { listOf<Pair<String, () -> Action>>(
                    *(if (msg.failed) arrayOf<Pair<String, () -> Action>>("Send again" to { leave(); resend(c, msg) }) else emptyArray()),
                    "Reply" to { reply(c, Screen.THREAD) },
                    "Forward" to { forward(msg) },
                    "Delete" to { ask("Delete message?", msg.body.take(60), "No, keep it", "Yes, delete it") { leave(); deleteMessage(c, msg) } },
                ) }
            Key.SOFT_RIGHT -> { val row = (c.msgs.size - 1 - selected + chatHead).coerceIn(0, c.msgs.size + chatHead - 1); leave(); if (screen == Screen.CHAT) selected = row; Action.Redraw }
            Key.CALL -> Action.Call(c.address)
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun startWrite(to: String, back: Screen, label: String = "", wa: Boolean = false): Action {
        writeTo = to; writeText = ""; cursor = 0; writeBack = back; writeMode = 0; lastDigit = -1; commit()
        writeWa = wa; writeLabel = label; writeSearch = false; writeRadio = false; writeWifi = null; writeHead = null; writeDone = null; writeExact = false; writeNumeric = false; writePerson = false
        writeField = if (to.isEmpty()) 0 else 1
        writePhoto = ""; writeGroup = emptyList()
        writeText = drafts[draftKey()].orEmpty(); cursor = writeText.length
        goTo(Screen.WRITE)
        return Action.Redraw
    }

    private fun leaveWrite(): Action { leave(); return Action.Redraw }

    private fun write(key: Key, digit: Int, now: Long): Action =
        emojiBox?.let { emojiKey(it, key, digit) } ?: if (writeField == 0) writeToField(key, digit) else if (writeField == 2) writeBar(key, digit, now) else writeBody(key, digit, now)

    /** The buttons under the text box, left to right: the microphone, then emoji and, writing on WhatsApp, stickers. */
    val writeButtons: List<WriteButton> get() {
        val message = writeHead == null && !writeSearch && writeWifi == null && !writeExact // emoji belong in messages, not in names, searches or passwords
        return (if (voiceShown) listOf(WriteButton.MIC) else emptyList()) + (if (message) listOf(WriteButton.EMOJI) else emptyList()) +
            (if (message && writeWa && stickersAvailable) listOf(WriteButton.STICKER) else emptyList()) +
            (if (message && !writeWa && photosAllowed) listOf(WriteButton.PHOTO) else emptyList())
    }
    private var writeButtonIndex = 0
    /** Whether this mode lets photos be looked at, and so sent. */
    var photosAllowed = false
    /** The photo going with the text being written (empty for none), and everyone a group reply goes to. */
    var writePhoto = ""
        private set
    private var writeGroup: List<String> = emptyList()
    fun photoChosen(source: String) { if (screen == Screen.WRITE && !writeWa) { writePhoto = source; writeField = 1 } }
    /** Who the text is to, as the write screen names it. */
    val writeHeading: String get() = writeLabel.ifBlank { writeTo } + (if (writePhoto.isEmpty()) "" else " + photo")
    /** The button with the focus, while the row has it. */
    val writeButton: WriteButton? get() = if (writeField == 2) writeButtons.let { it.getOrNull(writeButtonIndex.coerceIn(0, (it.size - 1).coerceAtLeast(0))) } else null
    /** Whether the app carries the sticker library. */
    var stickersAvailable = true

    /**
     * The button row has the focus: Left and Right move along it, OK uses a button (the microphone is held, which the activity
     * handles), Up or the right key goes back to the text, and any other key goes back and types.
     */
    private fun writeBar(key: Key, digit: Int, now: Long): Action = when (key) {
        Key.UP, Key.SOFT_RIGHT -> { writeField = 1; Action.Redraw }
        Key.LEFT -> { writeButtonIndex = (writeButtonIndex - 1).coerceAtLeast(0); Action.Redraw }
        Key.RIGHT -> { writeButtonIndex = (writeButtonIndex + 1).coerceAtMost(writeButtons.size - 1); Action.Redraw }
        Key.OK, Key.SOFT_LEFT -> when (writeButton) {
            // the focus goes back to the text as the picker opens: leaving it without choosing must not strand it on the button, with no Send
            WriteButton.EMOJI -> { writeField = 1; commit(); box = io.github.durkimat.phoneguard.picker.EmojiBox(emojiSource()); Action.Redraw }
            WriteButton.STICKER -> { writeField = 1; Action.PickSticker }
            // chosen again with one attached, it comes off
            WriteButton.PHOTO -> { writeField = 1; if (writePhoto.isEmpty()) Action.PickPhoto else { writePhoto = ""; notice = "Photo removed"; Action.Redraw } }
            WriteButton.MIC -> if (key == Key.OK) { notice = "Hold OK and speak"; Action.Redraw } else Action.None
            null -> Action.None
        }
        Key.DOWN -> Action.None
        Key.END -> { goHome(); Action.Redraw }
        else -> { writeField = 1; writeBody(key, digit, now) }
    }

    /** An emoji chosen in the picker goes in at the cursor, and typing carries on. */
    fun insertEmoji(emoji: String) {
        if (screen != Screen.WRITE || writeText.length + emoji.length > 480) return
        commit(); insert(emoji); lastDigit = -1; writeField = 1
    }

    /**
     * A sticker chosen in the picker is going to the chat being written to. With nothing typed the write screen has done its job and
     * closes; typed words stay where they are. Returns the chat, or null when we are no longer writing on WhatsApp.
     */
    fun stickerChosen(): String? {
        if (screen != Screen.WRITE || !writeWa || writeTo.isBlank()) return null
        val chat = writeTo
        if (writeText.isEmpty()) leave() else writeField = 1
        return chat
    }

    private fun writeToField(key: Key, digit: Int): Action = when (key) {
        Key.DIGIT -> if (writeTo.length < 20 && digit in 0..9) { writeTo += digit; Action.Redraw } else Action.None
        Key.STAR -> if (writeTo.isEmpty()) { writeTo = "+"; Action.Redraw } else Action.None
        Key.SOFT_RIGHT -> if (writeTo.isNotEmpty()) { writeTo = writeTo.dropLast(1); Action.Redraw } else leaveWrite()
        Key.DOWN -> { writeField = 1; Action.Redraw }
        Key.OK, Key.RIGHT, Key.SOFT_LEFT -> if (writeTo.isEmpty()) { picking = true; openContacts(Screen.WRITE) } else { writeField = 1; Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun writeBody(key: Key, digit: Int, now: Long): Action = when (key) {
        Key.DIGIT -> {
            if (t9 && digit in 2..9) predictDigit(digit)
            else { commit(); typeKey(digit, now) }
            Action.Redraw
        }
        // * steps through the other words for the keys just pressed, like a Nokia; otherwise it types punctuation
        Key.STAR -> { if (t9 && seq.isNotEmpty()) nextWord() else { commit(); typeKey(10, now) }; Action.Redraw }
        Key.POUND -> { commit(); writeMode = (writeMode + 1) % modes.size; lastDigit = -1; Action.Redraw }
        Key.UP -> { commit(); if (writeGroup.isEmpty()) writeField = 0; Action.Redraw }
        Key.DOWN -> if (writeButtons.isNotEmpty()) { commit(); writeField = 2; writeButtonIndex = 0; Action.Redraw } else Action.None
        Key.LEFT -> { commit(); cursor = Graphemes.previous(writeText, cursor); lastDigit = -1; Action.Redraw }
        Key.RIGHT -> { commit(); cursor = Graphemes.after(writeText, cursor); lastDigit = -1; Action.Redraw }
        Key.OK, Key.SOFT_LEFT -> { commit(); writeDone?.let { f -> writeDone = null; writeHead = null; leave(); return f(writeText.trim()) }; if (writeWifi != null) { val n = writeWifi!!; leaveTo(Screen.WIFI, 0); writeWifi = null; Action.WifiJoin(n.ssid, writeText, n.caps, n.id) } else if (writeSearch && writeRadio) { if (writeText.isBlank()) Action.None else { val q = writeText.trim(); writeRadio = false; writeSearch = false; radioRes = emptyList(); radioStatus = "Searching..."; radioResTitle = "Stations"; leave(); goTo(Screen.RADIORES); Action.RadioSearch(q) } } else if (writeSearch) { if (writeText.isBlank()) Action.None else { val q = writeText.trim(); leave(); goTo(Screen.SEARCHRES); spResults = emptyList(); spStatus = "Searching..."; Action.SpSearch(q) } } else if ((writeText.isBlank() && writePhoto.isEmpty()) || writeTo.isBlank()) Action.None else {
            val a = if (writeWa) Action.SendWa(writeTo, writeText.trim())
                else if (writeGroup.isNotEmpty()) Action.SendMms(writeGroup, writeTo, writeText.trim(), writePhoto)
                else if (writePhoto.isNotEmpty()) Action.SendMms(listOf(writeTo), "", writeText.trim(), writePhoto)
                else Action.Send(writeTo, writeText.trim())
            leaveTo(Screen.MESSAGES, 0); notice = "Message sent"
            a
        } }
        Key.SOFT_RIGHT -> when {
            seq.isNotEmpty() -> { unpress(); Action.Redraw }
            cursor > 0 -> { val from = Graphemes.previous(writeText, cursor); writeText = writeText.removeRange(from, cursor); cursor = from; lastDigit = -1; Action.Redraw }
            writeText.isEmpty() -> leaveWrite()
            else -> Action.None
        }
        Key.CALL -> if (writeTo.isNotBlank() && writeHead == null && writeGroup.isEmpty()) Action.Call(writeTo) else Action.None
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    // ---- predictive text

    private fun predictDigit(d: Int) {
        if (writeText.length >= 480) return
        if (seq.isEmpty()) { compStart = cursor; compLen = 0 }
        seq += d
        lookUp()
    }

    private fun lookUp() {
        val p = predictor
        var found = p?.exact(seq).orEmpty()
        if (found.isEmpty() && p != null) found = p.longer(seq, 5).map { takeLetters(it, seq.length) }.distinct()
        if (found.isEmpty()) found = listOf(seq.map { tapChars[it - '0']!![0] }.joinToString(""))
        cands = found; candIdx = 0
        place()
    }

    private fun takeLetters(w: String, n: Int): String {
        var count = 0; val sb = StringBuilder()
        for (ch in w) { if (ch != '\'') { if (count == n) break; count++ }; sb.append(ch) }
        return sb.toString()
    }

    private fun nextWord() { candIdx = (candIdx + 1) % cands.size; place() }

    private fun unpress() {
        seq = seq.dropLast(1)
        if (seq.isEmpty()) {
            writeText = writeText.removeRange(compStart, compStart + compLen); cursor = compStart; compLen = 0; cands = emptyList()
        } else lookUp()
    }

    private fun place() {
        val word = caseWord(cands[candIdx], writeText.substring(0, compStart))
        writeText = writeText.substring(0, compStart) + word + writeText.substring(compStart + compLen)
        compLen = word.length
        cursor = compStart + compLen
    }

    /** Accepts the word on show and starts a new one. */
    private fun commit() { seq = ""; cands = emptyList(); compLen = 0; candIdx = 0 }

    private fun caseWord(w: String, before: String): String = when {
        modeName.endsWith("ABC") -> w.uppercase()
        w.any { it.isUpperCase() } -> w // names and "I" keep their capitals
        modeName.endsWith("Abc") && startsSentence(before) -> w.replaceFirstChar { it.uppercase() }
        else -> w
    }

    private fun startsSentence(before: String) = before.isEmpty() || before.endsWith(". ") || before.endsWith("! ") || before.endsWith("? ") || before.endsWith("\n")

    private val PW_SYMBOLS = "!@#\$%^&*()-_=+.,?:;/'\"[]{}\\|<>~`"

    private val tapChars = mapOf(
        0 to " 0", 1 to ".,?!'-@1", 2 to "abc2", 3 to "def3", 4 to "ghi4", 5 to "jkl5", 6 to "mno6", 7 to "pqrs7", 8 to "tuv8", 9 to "wxyz9",
        10 to ".,?!'-@:/()&",
    )

    /** Multi-tap typing: press a key again within a second to cycle its letters, like a Nokia without T9. */
    private fun typeKey(d: Int, now: Long) {
        if (writeText.length >= 480) return
        if (modeName == "123" && d <= 9) { insert(d.toString()); lastDigit = -1; return }
        val set = (if (exactTyping && d == 10) PW_SYMBOLS else if (exactTyping && d == 1) "1.-_@" else tapChars[d]) ?: return
        if (d == lastDigit && now - lastAt <= 1000 && cursor > 0) {
            tapIdx = (tapIdx + 1) % set.length
            val ch = style(set[tapIdx], writeText.substring(0, cursor - 1))
            writeText = writeText.substring(0, cursor - 1) + ch + writeText.substring(cursor)
        } else {
            tapIdx = 0
            insert(style(set[0], writeText.substring(0, cursor)))
        }
        lastDigit = d; lastAt = now
    }

    private fun style(c: Char, before: String): String = when {
        !c.isLetter() -> c.toString()
        modeName.endsWith("ABC") -> c.uppercase()
        modeName.endsWith("Abc") && startsSentence(before) -> c.uppercase()
        else -> c.toString()
    }

    private fun insert(t: String) { writeText = writeText.substring(0, cursor) + t + writeText.substring(cursor); cursor += t.length }

    /** From the dial pad, or to pick a recipient while writing, this is a sideways step; from anywhere else it opens on top of where you are. */
    private fun openContacts(from: Screen): Action {
        when (from) {
            Screen.DIAL -> { dialler = true; goTo(Screen.CONTACTS) }
            // picking a recipient is a step on top of the message, even when Contacts is further down the way here
            Screen.WRITE -> enter(Screen.CONTACTS)
            else -> { dialler = false; goTo(Screen.CONTACTS) }
        }
        return Action.Redraw
    }

    private fun contactOpen(): Action = contacts.getOrNull(selected)?.let {
        if (picking) { picking = false; writeTo = it.numbers.firstOrNull().orEmpty(); leave(); writeField = 1; Action.Redraw }
        else { contact = it; goTo(Screen.CONTACT); Action.Redraw }
    } ?: Action.None

    /** A number with no contact: something that can be saved (not a name, a short code or a withheld number). */
    private fun unsaved(number: String?): Boolean {
        val n = number.orEmpty().filter { it.isDigit() }
        return n.length >= 7 && number.orEmpty().all { it.isDigit() || it in "+ -()" } && contacts.none { c -> c.numbers.any { ContactRules.key(it) == ContactRules.key(n) } }
    }

    /** Rows above the messages in a chat: Reply, and "Save number" for a text from someone not in Contacts. */
    /** A text conversation ends with "Delete chat"; a WhatsApp one is left to WhatsApp. */
    private val chatTail: Int get() = if (!threadWa && convo?.msgs?.isNotEmpty() == true) 1 else 0

    /** A new message with the text already in it: choose who it goes to. */
    private fun forward(msg: Msg): Action {
        startWrite("", Screen.THREAD)
        val photo = msg.kind == "image" && msg.mediaPath.isNotEmpty() && mediaExists(msg.mediaPath)
        writeText = if (photo) Rich.caption(msg).trim() else msg.body; cursor = writeText.length
        if (photo) writePhoto = msg.mediaPath
        return Action.Redraw
    }

    private fun reply(c: Convo, back: Screen): Action {
        val group = !threadWa && c.group.isNotEmpty()
        startWrite(if (group) c.group else c.address, back, label = c.writeTo, wa = threadWa)
        if (group) writeGroup = c.members
        return Action.Redraw
    }

    private fun resend(c: Convo, msg: Msg): Action {
        val left = c.copy(msgs = c.msgs.map { if (it === msg) it.copy(failed = false) else it })
        convos = convos.map { if (it.id == c.id) left else it }; convo = left
        val picture = msg.kind == "image" && msg.mediaPath.isNotEmpty()
        return Action.Resend(c.address, msg, if (c.group.isNotEmpty()) c.members else listOf(c.address), c.group, if (picture) msg.mediaPath else "")
    }

    private fun deleteMessage(c: Convo, msg: Msg): Action {
        val left = c.copy(msgs = c.msgs - msg)
        leave()
        convos = convos.mapNotNull { if (it.id != c.id) it else left.takeIf { l -> l.msgs.isNotEmpty() } }
        if (left.msgs.isEmpty()) leaveTo(Screen.INBOX, 0) else { convo = left; selected = 0 }
        notice = "Deleted"
        return Action.DeleteMessages(c.id, listOf(msg), false)
    }

    /**
     * A short menu of things to do with what is on screen. It stays on the way back while one of them is open, and is asked
     * for its rows each time, so it never offers what has just been done (saving a number).
     */
    private var optionRows: () -> List<Pair<String, () -> Action>> = { emptyList() }
    private val options get() = optionRows()
    private var optionsTitle = "Options"
    private fun openOptions(title: String = "Options", rows: () -> List<Pair<String, () -> Action>>): Action { optionsTitle = title; optionRows = rows; enter(Screen.OPTIONS, 0); return Action.Redraw }
    private fun optionsKey(key: Key): Action = move(key, options.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> options.getOrNull(selected)?.let { it.second() } ?: Action.None
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun callOptions(e: CallEntry): Action = openOptions {
        listOfNotNull<Pair<String, () -> Action>>(
            "Call" to { leave(); Action.Call(e.number) },
            if (unsaved(e.number)) "Save number" to { openForm(contactForm(null, ContactRules.cleanNumber(e.number))); Action.Redraw } else null,
            "Delete" to { ask("Delete call?", e.name, "No, keep it", "Yes, delete it") { leave(); calls = calls - e; selected = selected.coerceAtMost((calls.size - 1).coerceAtLeast(0)); notice = "Deleted"; Action.DeleteCalls(e) } },
            "Delete all" to { ask("Delete call log?", "Every call listed goes.", "No, keep it", "Yes, delete all") { leave(); calls = emptyList(); selected = 0; notice = "Deleted"; Action.DeleteCalls(null) } },
        )
    }

    private val chatHead: Int get() = if (!threadWa && convo?.group.isNullOrEmpty() && unsaved(convo?.address)) 2 else 1

    /** `#` goes to the first contact of the next letter, `*` to that of the one before (the number keys choose entries, as in every list). */
    private fun jumpLetter(dir: Int): Action {
        if (contacts.isEmpty()) return Action.None
        val firsts = contacts.indices.filter { it == 0 || contacts[it].name.first().lowercaseChar() != contacts[it - 1].name.first().lowercaseChar() }
        selected = if (dir > 0) firsts.firstOrNull { it > selected } ?: 0 else firsts.lastOrNull { it < selected } ?: firsts.last()
        return Action.Redraw
    }

    /** The form for a new contact ([c] null) or a change to one; [number] fills in a number being saved. Save is the left soft key. */
    private fun contactForm(c: Contact?, number: String = ""): Form {
        var name = c?.name.orEmpty(); var one = c?.numbers?.getOrNull(0) ?: number; var two = c?.numbers?.getOrNull(1).orEmpty()
        val rest = c?.numbers?.drop(2).orEmpty()
        val rows: () -> List<FormRow> = {
            listOf(FormRow("Name", { name.ifEmpty { "-" } }, { name = it.trim() }, { name }, person = true),
                FormRow("Number", { one.ifEmpty { "-" } }, { one = ContactRules.cleanNumber(it) }, { one }, exact = true, numeric = true),
                FormRow("Other number", { two.ifEmpty { "-" } }, { two = ContactRules.cleanNumber(it) }, { two }, exact = true, numeric = true))
        }
        return Form(if (c == null) "New contact" else "Edit contact", "Save", rows) {
            val numbers = (listOf(one, two) + rest).filter { it.isNotEmpty() }.distinct()
            when {
                name.isEmpty() -> { notice = "Add a name"; Action.Redraw }
                numbers.isEmpty() -> { notice = "Add a number"; Action.Redraw }
                else -> { leave(); if (screen == Screen.CONTACT) leave(); notice = "Saved"; Action.ContactSave(c?.id ?: 0, name, numbers) }
            }
        }
    }

    private fun contactList(key: Key, digit: Int): Action = move(key, contacts.size) ?: when (key) {
        Key.SOFT_LEFT -> when { picking -> contactOpen(); dialler -> { goTo(Screen.DIAL); Action.Redraw }; else -> { openForm(contactForm(null)); Action.Redraw } }
        Key.POUND -> jumpLetter(1)
        Key.STAR -> jumpLetter(-1)
        Key.OK -> contactOpen()
        Key.SOFT_RIGHT -> {
            picking = false
            leave()
            Action.Redraw
        }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    /** Which number each of the keys 2 to 9 rings when held on the home screen; key 1 is the voicemail box. */
    var speedDials: Map<Int, String> = emptyMap()
    var onSpeedDial: (Int, String) -> Unit = { _, _ -> }
    private fun nameOf(number: String): String {
        val d = number.filter { it.isDigit() }.takeLast(9)
        return contacts.firstOrNull { c -> c.numbers.any { n -> n.filter { it.isDigit() }.takeLast(9) == d } }?.name ?: number
    }
    private fun speedKeyOf(c: Contact): Int? = speedDials.entries.firstOrNull { e -> c.numbers.any { it == e.value } }?.key
    private fun speedRow(c: Contact) = speedKeyOf(c)?.let { "Speed dial: key $it" } ?: "Speed dial"
    private fun setSpeed(key: Int, number: String) {
        speedDials = if (number.isEmpty()) speedDials - key else speedDials + (key to number)
        onSpeedDial(key, number)
    }
    /** Nine rows, so that the number of a row is the key it stands for. */
    private fun chooseSpeedKey(c: Contact): Action {
        val number = c.numbers.firstOrNull() ?: return Action.None
        return openOptions("Speed dial") {
            (1..9).map { k ->
                val label = if (k == 1) "Voicemail" else speedDials[k]?.let { nameOf(it) } ?: "-"
                label to {
                    if (k == 1) { notice = "Key 1 is voicemail"; Action.Redraw }
                    else {
                        val mine = speedDials[k] == number
                        speedKeyOf(c)?.let { setSpeed(it, "") }
                        if (!mine) setSpeed(k, number)
                        leave(); notice = if (mine) "Key $k cleared" else "Hold $k to call ${c.name}"; Action.Redraw
                    }
                }
            }
        }
    }

    /** A number key held: it was pressed on the home screen, so the dialler shows just that digit. */
    fun heldDigit(d: Int): Action {
        if (screen != Screen.DIAL || dialNumber != d.toString()) return Action.None
        if (d == 1) { dialNumber = ""; goHome(); return Action.Voicemail }
        val number = speedDials[d] ?: run { notice = "Nothing on key $d"; return Action.Redraw }
        dialNumber = number
        return Action.PlaceCall(number)
    }

    private fun contactDetail(key: Key, digit: Int): Action {
        val c = contact ?: run { goHome(); return Action.Redraw }
        val count = c.numbers.size + 1 + (if (c.fixed) 0 else 2) + (if (c.numbers.isEmpty()) 0 else 1)
        return move(key, count) ?: when (key) {
            Key.OK, Key.SOFT_LEFT, Key.CALL ->
                if (key == Key.CALL && c.numbers.isNotEmpty()) Action.Call(c.numbers[selected.coerceAtMost(c.numbers.size - 1)])
                else if (c.numbers.isNotEmpty() && selected == count - 1) chooseSpeedKey(c)
                else if (selected < c.numbers.size) Action.Call(c.numbers[selected])
                else if (selected == c.numbers.size) startWrite(c.numbers.firstOrNull() ?: "", Screen.CONTACT)
                else if (selected == c.numbers.size + 1) { openForm(contactForm(c)); Action.Redraw }
                else ask("Delete contact?", c.name, "No, keep it", "Yes, delete it") { leaveTo(Screen.CONTACTS, 0); notice = "Deleted"; Action.ContactDelete(c.id) }
            Key.SOFT_RIGHT -> { leave(); if (screen == Screen.CONTACTS) selected = contacts.indexOf(c).coerceAtLeast(0); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    /**
     * On the "Are you sure?" pages the first lines are plain text, not choices: they carry no number, the cursor never lands on them, and a number key never
     * picks anything (a stray key must not erase the phone). Everywhere else this is 0.
     */
    val plainRows: Int get() = when {
        screen == Screen.FIRSTRUN && firstConfirm == "open" -> 4
        screen == Screen.PHONETYPE && confirmErase -> 4
        else -> 0
    }

    private fun move(key: Key, size: Int): Action? {
        val lo = plainRows.coerceAtMost(size)
        val n = size - lo
        return when (key) {
            Key.UP -> if (n <= 0) Action.None else { selected = lo + ((selected.coerceAtLeast(lo) - lo - 1 + n) % n); Action.Redraw }
            Key.DOWN -> if (n <= 0) Action.None else { selected = lo + ((selected.coerceAtLeast(lo) - lo + 1) % n); Action.Redraw }
            else -> null
        }
    }

    private fun open(item: MenuItem?): Action = when {
        item == null -> Action.None
        item.pkg == SETTINGS_PKG -> { enter(Screen.SETTINGS); Action.Redraw }
        item.pkg == contactsApp -> openContacts(Screen.MENU)
        item.pkg == messagesApp -> openMessages()
        item.pkg == dialerApp -> openPhoneMenu()
        item.pkg == CLOCK_PKG -> openClock()
        item.pkg == CALC_PKG -> { calc.allClear(); enter(Screen.CALC); Action.Redraw }
        item.pkg == CALLLOG_PKG -> openCallLog(Screen.MENU)
        item.pkg == CAMERA_PKG -> Action.OpenCamera
        item.pkg == GALLERY_PKG -> Action.OpenGallery
        item.pkg == MUSIC_PKG -> { enter(Screen.MUSICMENU); Action.Redraw }
        item.pkg == WHERE_PKG -> whereStart("")
        item.pkg == RUNNING_PKG -> { enter(Screen.RUNNING); Action.Redraw }
        item.pkg == NOTES_PKG -> { enter(Screen.NOTES); Action.Redraw }
        item.pkg == CALENDAR_PKG -> openCalendar()
        item.pkg == MAIL_PKG -> openMail()
        item.pkg == WEATHER_PKG -> { enter(Screen.WEATHER); Action.Redraw }
        item.pkg == GAMES_PKG -> { enter(Screen.GAMES); Action.Redraw }
        item.pkg == APPS_PKG -> { enter(Screen.APPS); Action.Redraw }
        item.pkg == EXTRAS_PKG -> { enter(Screen.EXTRAS); Action.Redraw }
        else -> Action.Launch(item.pkg)
    }

    // ---- editions (docs/plan-two-editions.md) ----
    /** "first_boot", "open" or "family"; set by the activity. A first-boot phone shows the first-run screen until the person chooses. */
    var edition = ""
        set(v) { field = v; if (v == "first_boot" && screen != Screen.FIRSTRUN && !firstRunLeft()) { trail.clear(); screen = Screen.FIRSTRUN; selected = 0; firstConfirm = null } }
    /** The options of an Open phone, as saved on the phone. */
    var openOpts: Map<String, String> = emptyMap()
    private var firstConfirm: String? = null
    private var confirmErase = false
    /** True while the person is in a screen reached from first-run (Wi-Fi and so on), so the first-run screen is not forced back over it. */
    private fun firstRunLeft() = trail.any { it.screen == Screen.FIRSTRUN } || screen in setOf(Screen.WIFI, Screen.WIFINET, Screen.BT, Screen.BTDEV, Screen.TIMEZONE, Screen.LANGUAGE)

    /** The wizard's place: 0 Wi-Fi, 1 time and language, 2 phone type. */
    var wizStep = 0
        private set
    var tzId: String = java.util.TimeZone.getDefault().id
    var langTag: String = java.util.Locale.getDefault().toLanguageTag()

    private val firstRunRows: List<String> get() = when {
        firstConfirm == "open" -> listOf("Nothing is locked.", "No parent controls.", "Changing this later", "erases the phone.", "No, go back", "Yes, Open phone")
        wizStep == 0 -> listOf("Choose Wi-Fi", if (connWifi == 1) "Next" else "Skip")
        wizStep == 1 -> listOf("Time zone: " + Regional.zoneName(tzId), "Language: " + Regional.languageName(langTag), "Next", "Back")
        else -> listOf("Open phone", "Family phone", "Back")
    }

    private fun pickKey(key: Key, size: Int, choose: (Int) -> Action): Action = move(key, size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> { val a = choose(selected); leave(); a }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** On a question that erases or cannot be undone a number key must never choose: only Select on the highlighted row does. */
    private fun inConfirm() = (screen == Screen.FIRSTRUN && firstConfirm != null) || (screen == Screen.PHONETYPE && confirmErase)

    private fun firstRunKey(key: Key): Action = move(key, firstRunRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> if (firstConfirm == "open") when (selected) {
            4 -> { firstConfirm = null; selected = 0; Action.Redraw }
            5 -> { edition = "open"; firstConfirm = null; goHome(); Action.ChooseOpen }
            else -> Action.None
        } else when (wizStep) {
            0 -> if (selected == 0) { enter(Screen.WIFI); Action.WifiLoad } else { wizStep = 1; selected = 0; Action.Redraw }
            1 -> when (selected) {
                0 -> { enter(Screen.TIMEZONE, Regional.zones.indexOfFirst { it.id == tzId }.coerceAtLeast(0)); Action.Redraw }
                1 -> { enter(Screen.LANGUAGE, Regional.languages.indexOfFirst { it.id.equals(langTag, true) || it.id.startsWith(langTag.substringBefore('-') + "-", true) }.coerceAtLeast(0)); Action.Redraw }
                2 -> { wizStep = 2; selected = 0; Action.Redraw }
                else -> { wizStep = 0; selected = 0; Action.Redraw }
            }
            else -> when (selected) {
                0 -> { firstConfirm = "open"; selected = 4; Action.Redraw }
                1 -> Action.StartFamily
                else -> { wizStep = 1; selected = 2; Action.Redraw }
            }
        }
        Key.SOFT_RIGHT -> if (firstConfirm != null) { firstConfirm = null; selected = 0; Action.Redraw } else if (wizStep > 0) { wizStep--; selected = 0; Action.Redraw } else Action.None
        else -> Action.None // End does nothing until a choice is made
    }

    private val phoneTypeRows: List<String> get() = when {
        edition == "family" -> listOf("Family phone", "Set by your parent", "Parent can release it")
        confirmErase -> listOf("This erases the", "whole phone:", "contacts, messages", "and settings.", "No, go back", "Erase and restart")
        else -> listOf("Open phone", "Lost PIN = erase phone", "Switch to Family (erases)")
    }

    private fun phoneTypeKey(key: Key): Action = move(key, phoneTypeRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when {
            edition == "family" -> Action.None
            confirmErase -> when (selected) { 4 -> { confirmErase = false; selected = 2; Action.Redraw }; 5 -> Action.EraseAndRestart; else -> Action.None }
            selected == 2 -> { confirmErase = true; selected = 4; Action.Redraw }
            else -> Action.None
        }
        Key.SOFT_RIGHT -> if (confirmErase) { confirmErase = false; selected = 2; Action.Redraw } else { leave(); Action.Redraw }
        Key.END -> { confirmErase = false; goHome(); Action.Redraw }
        else -> Action.None
    }

    private val openOptRows: List<String> get() = OpenConfig.options.map { it.label + ": " + OpenConfig.nameOf(openOpts, it) } +
        ("Spotify Client ID: " + (if (openOpts["spotifyClientId"].isNullOrEmpty()) "not set" else "set"))

    private fun openOptsKey(key: Key): Action = move(key, openOptRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> OpenConfig.options.getOrNull(selected)?.let { o ->
            val v = OpenConfig.step(openOpts, o, 1); openOpts = openOpts + (o.key to v); Action.SaveOpenOption(o.key, v)
        } ?: startText("Spotify Client ID", openOpts["spotifyClientId"].orEmpty(), Screen.OPENOPTS, exact = true) { v ->
            openOpts = openOpts + ("spotifyClientId" to v.trim()); Action.SaveOpenOption("spotifyClientId", v.trim())
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun settings(key: Key, digit: Int): Action = move(key, groupRows(screen).size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> openSetting(groupRows(screen).getOrNull(selected))
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    /** Opens the entry of a settings page that is called [name]. */
    private fun openSetting(name: String?): Action {
        var out: Action = Action.Redraw
        when (name) {
            "Look" -> enter(Screen.LOOK)
            "Sound" -> enter(Screen.SOUNDSET)
            "Battery" -> { enter(Screen.BATTERY); out = Action.Redraw }
            "About phone" -> { enter(Screen.ABOUT); scroll = 0; showAbout(); out = Action.AboutLoad }
            "Typing" -> enter(Screen.TYPING, if (predictiveOn) 0 else 1)
            "Calls" -> { pushForm(callsForm()); out = Action.Redraw }
            "Messages" -> { pushForm(messagesForm()); out = Action.Redraw }
            "Media volume" -> { pushForm(singleVolumeForm("Media volume", 2)); out = Action.Redraw }
            "Call volume" -> { pushForm(singleVolumeForm("Call volume", 3)); out = Action.Redraw }
            "This phone" -> enter(Screen.THISPHONE)
            "Running Apps" -> out = open(extraItems.firstOrNull { it.pkg == RUNNING_PKG })
            "Theme" -> enter(Screen.THEME, Themes.all.indexOfFirst { it.id == theme }.coerceAtLeast(0))
            "Font" -> enter(Screen.FONT, Fonts.all.indexOfFirst { it.id == font }.coerceAtLeast(0))
            "Menu style" -> if (calm) { choiceKey = "calm_menu"; enter(Screen.CHOICE, choiceOpts.indexOfFirst { it.id == choiceCurrent }.coerceAtLeast(0)) } else enter(Screen.MENUSTYLE, MenuStyles.all.indexOfFirst { it.id == menuStyle }.coerceAtLeast(0))
            "Appearance" -> enter(Screen.APPEARANCE)
            "Brightness" -> { pushForm(brightnessForm()); out = Action.Redraw }
            "Ringer mode" -> { pushForm(ringerForm()); out = Action.Redraw }
            "Sound test" -> enter(Screen.SOUNDTEST)
            "WhatsApp" -> enter(Screen.WASET)
            "Android settings" -> out = Action.Launch("com.android.settings")
            "Connections" -> enter(Screen.CONNECTIONS)
            "Time zone" -> enter(Screen.TIMEZONE, Regional.zones.indexOfFirst { it.id == tzId }.coerceAtLeast(0))
            "Screen lock" -> out = openLock()
            "Language" -> enter(Screen.LANGUAGE, Regional.languages.indexOfFirst { it.id.equals(langTag, true) || it.id.startsWith(langTag.substringBefore('-') + "-", true) }.coerceAtLeast(0))
            "Phone options" -> enter(Screen.OPENOPTS)
            "Phone type" -> { confirmErase = false; enter(Screen.PHONETYPE) }
        }
        return out
    }

    private fun menuStyles(key: Key, digit: Int): Action = move(key, MenuStyles.all.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> { menuStyle = MenuStyles.all[selected].id; leave(); Action.SaveMenuStyle(menuStyle) }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    private fun fonts(key: Key, digit: Int): Action = move(key, Fonts.all.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> { font = Fonts.all[selected].id; leave(); Action.SaveFont(font) }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    /** Preset first, then the settings the skin in use has (window frame, colour, wallpaper and shadow belong to the Mac look). */
    private val appearanceKeys: List<String> get() = if (calm) CalmChoices.keys.filter { it != "calm_menu" } else listOf("preset") + (if (Themes.byId(theme).skin == "mac") listOf("windows", "colour", "wall", "shadow") else emptyList()) + listOf("bars", "font_display", "font_text", "font_label")
    private val choiceOpts: List<Opt> get() = when {
        choiceKey == "preset" -> Presets.all.map { Opt(it.id, it.name) }
        choiceKey == "calm_wall" -> CalmChoices.wall.filter { it.id != "photo" || wallPhotoThere } + Opt(PICK_PHOTO, if (wallPhotoThere) "Another photo..." else "One of your photos...")
        Choices.isFont(choiceKey) -> listOf(Opt("", "Same as Font")) + Choices.fonts
        else -> Choices.of(choiceKey)
    }
    /** The id of the choice in force (a font role with none is the empty id), or null for the presets, which have no current one. */
    private val choiceCurrent: String? get() = if (choiceKey == "preset") null else style[choiceKey] ?: if (Choices.isFont(choiceKey)) "" else null

    private fun appearance(key: Key): Action = move(key, appearanceKeys.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> { choiceKey = appearanceKeys[selected]; enter(Screen.CHOICE, choiceOpts.indexOfFirst { it.id == choiceCurrent }.coerceAtLeast(0)); Action.Redraw }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    private fun choice(key: Key): Action = move(key, choiceOpts.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> {
            val o = choiceOpts[selected]
            val a: Action = if (o.id == PICK_PHOTO) Action.PickWallpaper else if (choiceKey == "preset") {
                Presets.byId(o.id)?.let { theme = it.theme; menuStyle = it.menuStyle; style = it.style }
                Action.SavePreset(o.id)
            } else { style = style.with(choiceKey, o.id.ifEmpty { null }); Action.SaveOption(choiceKey, o.id) }
            leave(); a
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    private fun themes(key: Key, digit: Int): Action = move(key, Themes.all.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> { theme = Themes.all[selected].id; leave(); Action.SaveTheme(theme) }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    // The two labels at the bottom of the screen belong to the two keys under the screen (left key =
    // left label, right key = right label), like a real Nokia. D-pad Left and Right do the same.
    // ---- the symbols on the home screen, reached with the keypad (the same places a touch goes to)
    /** What can be chosen on the home screen without touch, top to bottom: the status symbols, the weather, the notification symbols. */
    class HomeTarget(val kind: String, val l: Float, val t: Float, val r: Float, val b: Float, val badge: Badge? = null) {
        /** Stays the same while other symbols come and go, so the highlight can stay on the same thing. */
        val id: String get() = if (badge != null) "badge:${badge.kind}" else kind
    }

    /** One of the six numbered zones of the home screen (1 status, 2 data, 3 weather, 4 time, 5 now, 6 activity) with what can be chosen in it, left to right. */
    class HomeZone(val n: Int, val items: List<HomeTarget>)

    /** Which of [homeTargets] has the highlight, or -1 when none (the normal home screen). */
    val homeFocus: Int get() { val r = resolveSel() ?: return -1; return homeTargets().indexOfFirst { it.id == r.second.id } }

    /** The pages of zone 5 (the strip under the date), in order: "music" (when something plays or is paused), then "event" (the next calendar event). */
    var nowPages: List<String> = emptyList()
        private set
    var nowPage = 0
        private set
    /** Whether music is playing (not paused): the right key then goes straight to Now playing. */
    var musicOn = false
    /** Set by the app: whether the slide between pages is wanted (the phone's animation scale is not zero). */
    var animationsOn: () -> Boolean = { true }
    private var slideFrom: String? = null
    private var slideDir = 1
    private var slideAt = 0L

    /** The page that is leaving, the direction (+1 the new page comes from the right) and how far the slide has got (0..1), or null when none is running. */
    fun nowSlide(): Triple<String, Int, Float>? {
        val from = slideFrom ?: return null
        val t = (System.currentTimeMillis() - slideAt) / NOW_SLIDE_MS.toFloat()
        if (t >= 1f) { slideFrom = null; return null }
        return Triple(from, slideDir, t.coerceAtLeast(0f))
    }

    fun setNowPages(pages: List<String>) {
        if (pages == nowPages) return
        val cur = nowPages.getOrNull(nowPage)
        nowPages = pages; nowPage = pages.indexOf(cur).takeIf { it >= 0 } ?: 0; slideFrom = null
    }

    private fun pageTo(i: Int, dir: Int) {
        slideFrom = if (animationsOn()) nowPages.getOrNull(nowPage) else null; slideDir = dir; slideAt = System.currentTimeMillis()
        nowPage = i
    }

    private fun zoneOf(t: HomeTarget) = when (t.kind) { "signal", "wifi", "bt", "battery" -> 1; "data" -> 2; "weather" -> 3; "clock" -> 4; "now" -> 5; else -> 6 }
    fun homeZones(): List<HomeZone> = homeTargets().groupBy { zoneOf(it) }.toSortedMap().map { HomeZone(it.key, it.value) }

    private var selZone = 0
    private var selId = ""
    private var selIdx = 0
    private fun clearSel() { selZone = 0; selId = ""; selIdx = 0 }
    private fun enterZone(z: HomeZone) {
        selZone = z.n
        if (z.n == 5) { selId = "now"; selIdx = 0 } else { selIdx = (z.items.size - 1) / 2; selId = z.items[selIdx].id } // the middle one (the left of two)
    }

    /** The zone and item that have the highlight. When what it was on has gone it moves to the nearest item of that zone (zone 5: its first page), or the nearest zone. */
    private fun resolveSel(): Pair<HomeZone, HomeTarget>? {
        if (selZone == 0) return null
        val zones = homeZones()
        val z = zones.firstOrNull { it.n == selZone } ?: zones.minByOrNull { Math.abs(it.n - selZone) }?.also { enterZone(it) } ?: run { clearSel(); return null }
        val t = z.items.firstOrNull { it.id == selId } ?: z.items[if (z.n == 5) 0 else selIdx.coerceIn(0, z.items.size - 1)]
        if (z.n == 5 && selId != t.id) nowPage = 0
        selId = t.id; selIdx = z.items.indexOf(t)
        return z to t
    }

    fun homeTargets(): List<HomeTarget> = buildList {
        // the top bar's boxes: one height, each centred on what it holds with the same room round it
        if (dataShown || wifiShown) add(HomeTarget("signal", 8f, BAR_BOX_TOP, if (dataShown || noSim) 105f else 64f, BAR_BOX_BOTTOM))
        if (wifiShown) add(HomeTarget("wifi", 114f, BAR_BOX_TOP, 162f, BAR_BOX_BOTTOM))
        if (btShown) add(HomeTarget("bt", 172f, BAR_BOX_TOP, 204f, BAR_BOX_BOTTOM))
        if (items.any { it.pkg == SETTINGS_PKG }) add(HomeTarget("battery", 404f, BAR_BOX_TOP, 474f, BAR_BOX_BOTTOM)) // the battery page lives under Settings: hidden where the mode hides Settings
        if (dataView != null) { val y = dataY(homeTitled); add(HomeTarget("data", 8f, if (homeTitled) 52f + y else 58f, 472f, if (homeTitled) 88f + y else 97f)) }
        if (weather != null) { val cy = weatherCy(homeTitled); add(HomeTarget("weather", 8f, cy - 34f, 472f, cy + 34f)) }
        add(clockTarget())
        if (nowPages.isNotEmpty()) add(HomeTarget("now", 8f, NOW_TOP, 472f, NOW_BOTTOM))
        badges.forEachIndexed { n, b -> val cx = badgeX(n, badges.size); add(HomeTarget("badge", (cx - 62f).coerceAtLeast(2f), ACT_BOX_TOP, (cx + 62f).coerceAtMost(478f), ACT_BOX_BOTTOM, b)) }
    }

    /** The highlighted symbol, for the skin to outline. */
    fun homeFocusTarget(): HomeTarget? = if (screen == Screen.HOME) resolveSel()?.second else null

    /** Which symbol of the activity row (zone 6) has the highlight, or -1: the row scrolls to show it. */
    fun homeBadgeIndex(): Int = homeFocusTarget()?.takeIf { it.badge != null }?.let { t -> badges.indexOfFirst { it === t.badge } } ?: -1

    private fun openNow(): Action = when (nowPages.getOrNull(nowPage)) {
        "music" -> { provider = playingProvider ?: provider; goTo(Screen.MUSIC); Action.Redraw }
        "event" -> openCalendar()
        else -> Action.Redraw
    }

    private fun homeFocusKey(key: Key): Action? {
        val zones = homeZones()
        val (z, t) = resolveSel() ?: return null
        val zi = zones.indexOfFirst { it.n == z.n }
        return when (key) {
            Key.UP, Key.DOWN -> { val to = zi + if (key == Key.UP) -1 else 1; if (to in zones.indices) enterZone(zones[to]) else clearSel(); Action.Redraw }
            Key.LEFT, Key.RIGHT -> {
                val d = if (key == Key.RIGHT) 1 else -1
                if (z.n == 5) { val n = nowPages.size; if (n > 1) pageTo((nowPage + d + n) % n, d) }
                else (selIdx + d).let { i -> if (i in z.items.indices) { selIdx = i; selId = z.items[i].id } }
                Action.Redraw
            }
            Key.END, Key.SOFT_RIGHT -> { clearSel(); Action.Redraw }
            Key.OK, Key.SOFT_LEFT -> {
                clearSel()
                when (t.kind) {
                    "signal" -> { openConnection(Screen.CONNECTIONS); Action.Redraw }
                    "wifi" -> { openConnection(Screen.WIFI); Action.WifiLoad }
                    "bt" -> { openConnection(Screen.BT); Action.BtLoad }
                    "battery" -> { enter(Screen.BATTERY); Action.Redraw }
                    "weather" -> openWeather()
                    "clock" -> openClock()
                    "data" -> { enter(Screen.DATA); Action.DataLoad }
                    "now" -> openNow()
                    else -> t.badge?.let { openBadge(it) } ?: Action.Redraw
                }
            }
            else -> { clearSel(); null } // any other key (digits, Call) leaves the highlight and does what it always did
        }
    }

    /** Up and Down move between zones, Left and Right inside the one that has the highlight. With nothing chosen the first Down enters the top zone and the first Up the bottom one; every other key does what it always did. */
    private fun home(key: Key, digit: Int): Action {
        if (selZone == 0) {
            val zones = homeZones()
            if (zones.isNotEmpty() && (key == Key.DOWN || key == Key.UP)) { enterZone(if (key == Key.DOWN) zones.first() else zones.last()); return Action.Redraw }
        } else homeFocusKey(key)?.let { return it }
        return homeKey(key, digit)
    }

    /** A long press of the right soft key on Home: Now playing when music plays, else the Music menu; nothing where the mode has no music. */
    fun openMusicFromHome(): Action {
        if (screen != Screen.HOME || items.none { it.pkg == MUSIC_PKG }) return Action.None
        if (musicOn) { provider = playingProvider ?: provider; goTo(Screen.MUSIC) } else goTo(Screen.MUSICMENU)
        return Action.Redraw
    }

    private fun homeKey(key: Key, digit: Int): Action = when (key) {
        Key.OK, Key.SOFT_LEFT -> { goTo(Screen.MENU); Action.Redraw }
        Key.SOFT_RIGHT -> openContacts(Screen.HOME) // Contacts in every mode; Music is a long press of the right soft key (see [openMusicFromHome])
        Key.CALL -> openPhoneMenu()
        Key.DIGIT -> if (digit in 0..9) { dialNumber = digit.toString(); dialler = true; enter(Screen.DIAL); Action.Redraw } else Action.None
        Key.STAR -> { dialNumber = "*"; dialler = true; enter(Screen.DIAL); Action.Redraw }
        Key.POUND -> { dialNumber = "#"; dialler = true; enter(Screen.DIAL); Action.Redraw }
        else -> Action.None
    }

    private val gameNames = listOf("Snake", "Pairs", "Blaster", "Seeds")
    /** Which game the how-to-play page is for. */
    var helpGame = 0
        private set

    /** What to do and which keys to use, one short line each, shown before a game starts. */
    val helpLines: List<String> get() = when (helpGame) {
        0 -> listOf("Eat the squares to grow.", "Don't hit a wall or your", "own tail.", "", "Arrows or 2 4 6 8: steer", "OK, 5 or left key: pause")
        1 -> listOf("Turn over two cards at a", "time and find every pair", "in as few moves as you can.", "", "Arrows or 2 4 6 8: move", "OK or 5: turn a card")
        2 -> listOf("Shoot the enemies and dodge", "their fire. Each stage ends", "with a boss.", "", "Arrows or 2 4 6 8: fly", "1 3 7 9: fly diagonally", "Your gun fires by itself.", "Hold OK or 5, then let go:", "a piercing beam", "# or 0: pod out or back", "Fly into crates for a pod,", "spread, bounce or speed.", "Left key or *: pause")
        else -> listOf("Your pits are the bottom row,", "your store is on the right.", "Pick a pit and sow its seeds", "round the board. End in your", "store for another go; end in", "an empty pit of yours to take", "the seeds opposite. Most", "seeds wins.", "", "Left/Right then OK, or 1 to 6")
    }

    /** Screens that are a plain list of rows, where a tap on a row chooses it. */
    private val rowScreens = setOf(Screen.CLOCK, Screen.ALARMS, Screen.WIFI, Screen.WIFINET, Screen.BT, Screen.BTDEV, Screen.MENU, Screen.SETTINGS, Screen.THEME, Screen.FONT, Screen.MENUSTYLE, Screen.APPEARANCE, Screen.CHOICE, Screen.CONTACTS, Screen.CONTACT, Screen.CALLLOG, Screen.INBOX, Screen.CHAT,
        Screen.APPS, Screen.GAMES, Screen.NOTES, Screen.MUSICMENU, Screen.PLAYLISTS, Screen.SEARCHRES, Screen.DEVICES, Screen.SOUNDTEST, Screen.WASET, Screen.WASETUP, Screen.WAREMOVE, Screen.WANAMES, Screen.TYPING, Screen.MESSAGES, Screen.WHATSAPP, Screen.CALLMENU, Screen.RADIO, Screen.RADIOMENU, Screen.SPOTIFYMENU, Screen.RADIOBROWSE, Screen.RADIORES, Screen.CONNECTIONS, Screen.CALENDAR, Screen.CALMENU, Screen.EVMENU, Screen.FORM, Screen.MAILBOX, Screen.MAILLIST, Screen.MAILMENU, Screen.FIRSTRUN, Screen.PHONETYPE, Screen.OPENOPTS, Screen.TIMEZONE, Screen.LANGUAGE, Screen.DATA, Screen.LOOK, Screen.SOUNDSET, Screen.THISPHONE, Screen.OPTIONS,
        Screen.LOCAL, Screen.LOCALNAMES, Screen.LOCALTRACKS, Screen.LOCALMENU, Screen.HOMELIB)

    private val connectionScreens = setOf(Screen.CONNECTIONS, Screen.WIFI, Screen.WIFINET, Screen.BT, Screen.BTDEV)
    /** The status-line symbols open the connection screens from anywhere: on top of where you are, or sideways when you are already in them. */
    private fun openConnection(to: Screen) { goTo(to) }

    private val noTouch = setOf(Screen.SNAKE, Screen.PAIRS, Screen.SHOOTER, Screen.SEEDS)

    /** The screens a skin draws by hand; everything else is a list of rows. */
    private val customScreens = setOf(Screen.HOME, Screen.WEATHER, Screen.BATTERY, Screen.ABOUT, Screen.NOTE, Screen.MUSIC, Screen.THREAD, Screen.WRITE, Screen.CALC, Screen.GAMEHELP, Screen.SNAKE, Screen.PAIRS, Screen.SHOOTER, Screen.SEEDS, Screen.WAPAIR, Screen.DIAL, Screen.CALL, Screen.CALMONTH, Screen.EVENT, Screen.MAILMSG)

    /** How the current screen is laid out. On a grid the D-pad moves in four directions, so Left and Right stop being soft-key aliases. */
    val layout: Layout get() = when {
        calm && screen == Screen.MENU && style.calmMenu == "cross" && items.isNotEmpty() -> Layout.CROSS
        calm && screen in menuScreens && style.calmMenu == "cards" -> Layout.CARDS
        screen == Screen.MENU && !calm && menuStyle == "grid" && items.isNotEmpty() -> Layout.GRID
        screen in customScreens -> Layout.CUSTOM
        else -> Layout.LIST
    }

    private var gridTop = 0

    /** The first row of tiles on screen when [visible] rows fit: it moves only as far as needed to keep the chosen tile in view. */
    fun gridFirstRow(visible: Int = GRID_ROWS): Int {
        val rows = (items.size + GRID_COLS - 1) / GRID_COLS
        val row = selected / GRID_COLS
        if (row < gridTop) gridTop = row else if (row > gridTop + visible - 1) gridTop = row - visible + 1
        gridTop = gridTop.coerceIn(0, (rows - visible).coerceAtLeast(0))
        return gridTop
    }

    /** Where a D-pad press takes the highlight on a grid of [n] tiles: Left and Right step through them in order, Up and Down move a row (wrapping within the column). */
    internal fun gridNeighbour(sel: Int, n: Int, key: Key): Int = when (key) {
        Key.LEFT -> (sel - 1 + n) % n
        Key.RIGHT -> (sel + 1) % n
        Key.DOWN -> if ((sel / GRID_COLS + 1) * GRID_COLS < n) minOf(sel + GRID_COLS, n - 1) else sel % GRID_COLS
        Key.UP -> if (sel >= GRID_COLS) sel - GRID_COLS else { val bottom = ((n - 1) / GRID_COLS) * GRID_COLS + sel % GRID_COLS; if (bottom < n) bottom else bottom - GRID_COLS }
        else -> sel
    }

    /** The name of the pixel icon that stands for a menu entry; entries without a picture of their own share a plain window. */
    fun iconFor(item: MenuItem): String = when {
        item.pkg == MUSIC_PKG -> "music"
        item.pkg == CAMERA_PKG || item.pkg == GALLERY_PKG || item.pkg in CAMERA_APPS -> "camera"
        item.pkg == APPS_PKG || item.pkg == RUNNING_PKG || item.pkg == EXTRAS_PKG -> "apps"
        item.pkg == GAMES_PKG -> "games"
        item.pkg == CALC_PKG -> "calculator"
        item.pkg == SETTINGS_PKG -> "settings"
        item.pkg == NOTES_PKG -> "notes"
        item.pkg == MAIL_PKG -> "mail"
        item.pkg == CALENDAR_PKG -> "calendar"
        item.pkg == CLOCK_PKG -> "alarm"
        item.pkg == WEATHER_PKG -> "weather"
        item.pkg == CALLLOG_PKG || item.pkg == dialerApp -> "calls"
        item.pkg == messagesApp -> "messages"
        item.pkg == contactsApp -> "contacts"
        item.pkg.contains("whatsapp", ignoreCase = true) -> "chat"
        else -> "app"
    }

    private var listTop = 0
    private var listScreen: Screen? = null

    /** The first row on screen in a list [visible] rows tall: it moves only as far as needed to keep the chosen row in view, or when swiped. */
    fun listFirst(visible: Int): Int {
        if (screen != listScreen) { listScreen = screen; listTop = 0 }
        if (selected < listTop) listTop = selected else if (selected > listTop + visible - 1) listTop = selected - visible + 1
        listTop = listTop.coerceIn(0, (rows.size - visible).coerceAtLeast(0))
        return listTop
    }

    /** A swipe moved the list by this many rows (positive shows later rows). True if anything moved. */
    fun scrollBy(deltaRows: Int): Boolean {
        if (screen !in rowScreens || screen in noTouch || layout == Layout.GRID) return false
        listFirst(LIST_VISIBLE)
        val n = (listTop + deltaRows).coerceIn(0, (rows.size - LIST_VISIBLE).coerceAtLeast(0))
        if (n == listTop) return false
        listTop = n
        selected = selected.coerceIn(listTop, (listTop + LIST_VISIBLE - 1).coerceAtMost((rows.size - 1).coerceAtLeast(0)))
        return true
    }

    /**
     * A touch, in the 480 by 640 design grid. Only reaches us where a mode allows touch (School blocks it). The two soft-key labels
     * at the bottom work as keys, a row in a list is chosen, and the weather on the home screen opens the forecast.
     */
    fun tap(x: Float, y: Float): Action {
        if (screen in noTouch) return Action.None // the games stay keypad classics
        if (y >= 576f) return onKey(if (x < 240f) Key.SOFT_LEFT else Key.SOFT_RIGHT)
        if (y < 46f && x in 105f..175f && screen != Screen.WIFI && wifiShown) { openConnection(Screen.WIFI); return Action.WifiLoad } // the Wi-Fi symbol in the status line
        if (y < 46f && x in 176f..215f && screen != Screen.BT && btShown) { openConnection(Screen.BT); return Action.BtLoad } // the Bluetooth symbol
        if (y < 46f && x < 105f && screen != Screen.CONNECTIONS && (dataShown || wifiShown)) { openConnection(Screen.CONNECTIONS); return Action.Redraw } // the signal and data symbols
        if (screen == Screen.MUSIC && music.active) { // touch: the big play/pause, and the previous and next words either side of it
            if (y in 300f..362f) return Action.SpectrumToggle // touch the bar to swap progress and spectrum
            if (y in 410f..500f && x in 180f..300f) return Action.MusicPlayPause
            if (y in 430f..490f && x < 150f) return Action.MusicPrevious
            if (y in 430f..490f && x > 330f) return Action.MusicNext
            return Action.None
        }
        if (screen == Screen.HOME) {
            if (weather != null && y in (weatherCy(homeTitled) - 34f)..(weatherCy(homeTitled) + 34f)) return openWeather()
            clockTarget().let { if (x in it.l..it.r && y in it.t..it.b) return openClock() }
            if (nowPages.isNotEmpty() && y in NOW_TOP..NOW_BOTTOM) return openNow()
            if (y in ACT_TAP_TOP..ACT_TAP_BOTTOM && badges.isNotEmpty()) return openBadge(badges[badgeAt(x)])
            return Action.None
        }
        if (layout == Layout.GRID) { // a tile is chosen by touching it
            val col = ((x - GRID_LEFT) / (GRID_TILE_W + GRID_GAP)).toInt()
            val row = ((y - GRID_TOP) / (GRID_TILE_H + GRID_GAP)).toInt()
            val idx = (gridFirstRow() + row) * GRID_COLS + col
            if (y >= GRID_TOP && x >= GRID_LEFT && col in 0 until GRID_COLS && row in 0 until GRID_ROWS && idx in items.indices) { selected = idx; return onKey(Key.OK) }
            return Action.None
        }
        if (screen in rowScreens && y >= 104f) {
            val idx = listFirst(LIST_VISIBLE) + ((y - 104f) / 62f).toInt()
            if (idx in rows.indices) { selected = idx; return onKey(Key.OK) }
        }
        return Action.None
    }

    /** The centre of badge [i] of [n] on the home screen's 480 wide grid. */
    fun badgeX(i: Int, n: Int): Float =
        if (n * 130f <= 460f) 240f + (i - (n - 1) / 2f) * 130f // they fit: centred
        else 20f + 65f + i * 130f - badgeOffset // too many to fit: the row starts at the left and is scrolled by [badgeOffset]

    /** How far the symbol row is scrolled left when it is wider than the screen (design pixels), and when a finger last moved it. */
    var badgeOffset = 0f
    var badgeDragAt = 0L

    /** How much wider than the screen the row is right now (0 when it fits). */
    fun badgeOverflow(): Float = (badges.size * 130f - 460f).coerceAtLeast(0f)

    /** A finger drags the row; true when it moved. */
    fun dragBadges(dx: Float): Boolean {
        val old = badgeOffset
        badgeOffset = (badgeOffset + dx).coerceIn(0f, badgeOverflow())
        badgeDragAt = System.currentTimeMillis()
        return badgeOffset != old
    }
    private fun badgeAt(x: Float): Int = badges.indices.minByOrNull { Math.abs(badgeX(it, badges.size) - x) } ?: 0

    /** Jump straight to what a home-screen symbol stands for: the text inbox, the WhatsApp chats or the call log. */
    private fun openBadge(b: Badge): Action = when (b.kind) {
        BadgeKind.SMS -> { threadWa = false; enter(Screen.INBOX, convos.indexOfFirst { it.unread > 0 }.coerceAtLeast(0)); Action.Redraw }
        BadgeKind.WHATSAPP -> { threadWa = true; enter(Screen.WHATSAPP, waConvos.indexOfFirst { it.unread > 0 }.coerceAtLeast(0)); if (waLinked) Action.WaOpen else Action.Redraw }
        BadgeKind.MISSED -> openCallLog(Screen.HOME)
        BadgeKind.NOTES -> { enter(Screen.NOTES); Action.Redraw }
        BadgeKind.MAIL -> { mailSentBox = false; enter(Screen.MAILLIST, mailInbox.indexOfFirst { it.unread }.coerceAtLeast(0)); Action.MailSync(false) }
        BadgeKind.MUSIC -> { provider = playingProvider ?: provider; goTo(Screen.MUSIC); Action.Redraw } // music is playing: straight to Now playing
    }

    /** A tap on the weather on the home screen (touch modes only: School blocks touches before they get here). */
    fun openWeather(): Action { if (screen != Screen.HOME || weather == null) return Action.None; enter(Screen.WEATHER); return Action.Redraw }

    /** The numbers on the battery page; the activity fills them in while the page is open. */
    var battery: BatteryInfo? = null

    /** What the music screen shows; the activity refreshes it about once a second while that screen is open. */
    /** The built-in entries Settings lists as groups of their own (Notifications, Running Apps), where the mode shows them; the activity fills it in. */
    var extraItems: List<MenuItem> = emptyList()
    var music: io.github.durkimat.phoneguard.music.MusicInfo = io.github.durkimat.phoneguard.music.MusicInfo.NONE
    var musicApp = false
    /** Spotify account state: signed in, the lists the screens show, and a short status line for an empty list. */
    var spSignedIn = false
    /** What is left of the sleep timer ("20 min"), or empty when it is off; set by the activity. */
    var sleepLabel = ""
    /** Now playing shows the spectrum analyser in place of the progress bar (a per-phone choice, kept by the activity). */
    var spectrum = false
    /** False until HA has sent a Spotify Client ID. */
    var spConfigured = true
    var spPlaylists: List<io.github.durkimat.phoneguard.music.SpItem> = emptyList()
    /** The playlists as Spotify gave them, what is pinned, and when each was last played; [spPlaylists] is these in the screen's order (pins first, then recent). */
    var spRaw: List<io.github.durkimat.phoneguard.music.SpItem> = emptyList()
    var spPins: Set<String> = emptySet()
    var spPlayed: Map<String, Long> = emptyMap()
    /** The downloaded playlists (the phone's own record) and the ones being downloaded now. */
    var spOffline: Map<String, io.github.durkimat.phoneguard.music.PlaylistOffline.Offline> = emptyMap()
    var spBusy: Set<String> = emptySet()
    /** True while the playlists shown are the downloaded ones from the record, because Spotify's list could not be loaded. */
    var spOfflineOnly = false
    var spNow: () -> Long = { System.currentTimeMillis() }

    /** Put [raw] (Spotify's order) on the screen in the screen's order, with a star before the pinned ones; the cursor stays on the same playlist. */
    fun setPlaylists(raw: List<io.github.durkimat.phoneguard.music.SpItem>) {
        val cur = spPlaylists.getOrNull(selected)?.uri
        spRaw = raw
        spPlaylists = io.github.durkimat.phoneguard.music.PlaylistOrder.order(raw, spPins, spPlayed, spNow()).map { val m = io.github.durkimat.phoneguard.music.PlaylistOffline.marker(it.uri, spPins, spOffline, spBusy); if (m.isEmpty()) it else it.copy(label = m + it.label) }
        if (cur != null) spPlaylists.indexOfFirst { it.uri == cur }.let { if (it >= 0) selected = it }
        if (selected >= spPlaylists.size) selected = (spPlaylists.size - 1).coerceAtLeast(0)
    }
    var spResults: List<io.github.durkimat.phoneguard.music.SpItem> = emptyList()
    var spDevices: List<io.github.durkimat.phoneguard.music.SpDevice> = emptyList()
    var spStatus = ""
    /** Tells whether a Spotify device is this phone (set by the activity, which knows the phone's name). */
    var spIsThisPhone: (io.github.durkimat.phoneguard.music.SpDevice) -> Boolean = { false }
    /** True while the text entry is a Spotify search rather than a message. */
    var writeSearch = false
    /** Set while the text screen is asking for the password of this Wi-Fi network. */
    var writeWifi: WifiNet? = null
        private set

    /** The notifications, newest first (the activity fills this in). */
    var notes: List<io.github.durkimat.phoneguard.notes.NoteItem> = emptyList()
    private var noteKeyShown: String? = null

    private fun notesKey(key: Key): Action = move(key, notes.size + (if (notes.isEmpty()) 0 else 1)) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> if (notes.isEmpty()) Action.None else if (selected >= notes.size) Action.ClearNotes else { noteKeyShown = notes[selected].key; goTo(Screen.NOTE); Action.Redraw }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** The note being read: OK opens its app (and clears it), 0 clears it, Back returns to the list. */
    val currentNote: io.github.durkimat.phoneguard.notes.NoteItem? get() = notes.firstOrNull { it.key == noteKeyShown }

    private fun noteDetailKey(key: Key, digit: Int): Action = when {
        key == Key.OK || key == Key.SOFT_LEFT -> currentNote?.let { Action.OpenNote(it.key) } ?: Action.None
        key == Key.DIGIT && digit == 0 -> currentNote?.let { leave(); selected = 0; Action.ClearNote(it.key) } ?: Action.None
        key == Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        key == Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** Which provider's Now playing screen is open, which one is playing (null if none), and each provider's state for the Music menu: 0 idle, 1 paused, 2 playing. */
    var provider = Provider.SPOTIFY
    var playingProvider: Provider? = null
    var provStatus: Map<Provider, Int> = emptyMap()

    /**
     * A provider's Now playing screen is that provider's own screen: OK plays and pauses; Up and Down (2 and 8 on Spotify) change the volume;
     * Left and Right step to the previous and next track (Spotify: 4 and 6 too) or preset (radio); the left key under the screen opens the
     * provider's menu; 0 steps the sleep timer; the right key goes back. Radio: 1 to 9 play a preset and * swaps progress and spectrum.
     * Spotify: 5 plays and pauses, 7 swaps progress and spectrum, * is shuffle and # repeat. With nothing playing OK opens the provider's picker.
     */
    private fun musicKey(key: Key, digit: Int): Action {
        val d = if (key == Key.DIGIT) digit else -1
        val radio = provider == Provider.RADIO
        val local = provider == Provider.LOCAL
        if (radio && d in 1..9) return if (d <= radioNames.size) Action.RadioPlay(d - 1) else Action.None
        return when {
            key == Key.SOFT_LEFT -> { menuPlaylist = null; goTo(if (radio) Screen.RADIOMENU else if (local) Screen.LOCALMENU else Screen.SPOTIFYMENU); Action.Redraw }
            key == Key.OK || (d == 5 && !radio) -> when {
                music.active -> Action.MusicPlayPause
                radio -> if (radioNames.isNotEmpty()) { goTo(Screen.RADIO); Action.Redraw } else Action.None
                local -> openLibrary()
                spSignedIn -> { goTo(Screen.PLAYLISTS); spStatus = "Loading..."; Action.SpLoad("playlists") }
                else -> Action.None
            }
            key == Key.RIGHT || (d == 6 && !radio) -> if (music.active) Action.MusicNext else Action.None
            key == Key.LEFT || (d == 4 && !radio) -> if (music.active) Action.MusicPrevious else Action.None
            key == Key.UP || (d == 2 && !radio) -> Action.MusicVolume(true)
            key == Key.DOWN || (d == 8 && !radio) -> Action.MusicVolume(false)
            key == Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            key == Key.POUND -> openSourcePicker() // change source
            d == 0 -> Action.SleepStep
            key == Key.STAR || (d == 7 && !radio) -> Action.SpectrumToggle // * on both; 7 still works on Spotify
            d == 3 && local -> Action.LocalShuffle
            d == 1 && local -> Action.LocalRepeat
            d == 3 && spSignedIn && !radio -> Action.SpShuffle
            d == 1 && spSignedIn && !radio -> Action.SpRepeat
            key == Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private val commonMusicRows: List<String> get() = listOf("Sleep timer: " + sleepLabel.ifEmpty { "off" }, "Bar shows: " + (if (spectrum) "spectrum" else "progress"))
    private fun commonMusicRow(row: String?): Action = when { row == null -> Action.None; row.startsWith("Sleep timer") -> Action.SleepStep; row.startsWith("Bar shows") -> Action.SpectrumToggle; else -> Action.None }

    /** What each provider's menu offers (the sleep timer and the bar are in each, as in the Music menu). */
    private val radioMenuRows: List<String> get() = listOf("Presets") + (if (radioMode == "any") listOf("Find station", "Browse stations") else emptyList()) + "Change source" + "Keys help" + (if ((provStatus[Provider.RADIO] ?: 0) != 0) listOf("Stop music") else emptyList())
    private val spotifyMenuRows: List<String> get() = (if (spSignedIn) listOf("Playlists", "Search", "Play on...") else if (spConfigured) listOf("Sign in to Spotify") else listOf("Spotify: set up in HA")) + "Change source" + (if (spSignedIn) listOf("What the marks mean", "Sign out of Spotify") else emptyList()) + "Keys help" + (if ((provStatus[Provider.SPOTIFY] ?: 0) != 0) listOf("Stop music") else emptyList()) + listOfNotNull(menuPlaylistRow())

    private fun radioMenuKey(key: Key): Action = move(key, radioMenuRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (val r = radioMenuRows.getOrNull(selected)) {
            "Presets" -> { goTo(Screen.RADIO, if (provider == Provider.RADIO && music.active) radioIndex.coerceAtLeast(0) else 0); Action.Redraw }
            "Find station" -> { startWrite("", Screen.RADIOMENU); writeField = 1; writeSearch = true; writeRadio = true; Action.Redraw }
            "Browse stations" -> { browseLevel = 0; goTo(Screen.RADIOBROWSE); Action.Redraw }
            "Change source" -> openSourcePicker()
            "Stop music" -> stopMusic(Provider.RADIO)
            "Keys help" -> openKeysHelp(wayHere.lastOrNull() ?: Screen.MUSIC)
            else -> Action.None
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** The playlist that was highlighted when the Spotify menu was opened from the Playlists screen: its Download / Remove download row comes last in the menu. */
    private var menuPlaylist: io.github.durkimat.phoneguard.music.SpItem? = null
    private fun menuPlaylistRow(): String? = menuPlaylist?.takeIf { io.github.durkimat.phoneguard.music.PlaylistOffline.idOf(it.uri) != null }?.let { if (it.uri in spOffline) "Remove download" else "Download playlist" }

    /** What `#` does on a playlist (also the menu row): download it for offline listening, or remove the download. */
    private fun offlineAction(sel: io.github.durkimat.phoneguard.music.SpItem): Action {
        val rec = spOffline[sel.uri]
        return when {
            sel.uri in spBusy -> { notice = "Already downloading"; Action.Redraw }
            io.github.durkimat.phoneguard.music.PlaylistOffline.idOf(sel.uri) == null -> Action.None
            else -> Action.SpOffline(sel.uri, rec?.name ?: spRaw.firstOrNull { it.uri == sel.uri }?.label ?: sel.label, rec != null)
        }
    }

    /** The line under the Playlists list: what is happening to the highlighted playlist. The keys that act on it are in the keys help. */
    fun playlistHint(): String {
        val sel = spPlaylists.getOrNull(selected) ?: return ""
        return when { sel.uri in spBusy -> "Downloading..."; sel.uri in spOffline -> "Downloaded"; else -> "" }
    }

    /** Stop (not pause) the provider, then Home with a notice: the strip and Now playing no longer show it. */
    fun stopMusic(p: Provider): Action { goHome(); notice = "Stopped"; return Action.MusicStop(p) }

    private fun spotifyMenuKey(key: Key): Action = move(key, spotifyMenuRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (val r = spotifyMenuRows.getOrNull(selected)) {
            "Playlists" -> { goTo(Screen.PLAYLISTS); spStatus = "Loading..."; Action.SpLoad("playlists") }
            "Search" -> startSearch()
            "Play on..." -> { goTo(Screen.DEVICES); spStatus = "Loading..."; Action.SpLoad("devices") }
            "Sign out of Spotify" -> Action.SpSignOut
            "Sign in to Spotify" -> Action.SpSignIn
            "Change source" -> openSourcePicker()
            "Stop music" -> stopMusic(Provider.SPOTIFY)
            "Keys help" -> openKeysHelp(wayHere.lastOrNull() ?: Screen.MUSIC)
            "What the marks mean" -> { enter(Screen.SPMARKS); Action.Redraw }
            "Download playlist", "Remove download" -> menuPlaylist?.let { offlineAction(it) } ?: Action.None
            else -> Action.None
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** The presets: the stations in order (the first nine are the number keys). */
    private val radioRows: List<String> get() = radioNames.ifEmpty { listOf("No stations") }

    private fun radioKey(key: Key): Action = move(key, maxOf(radioRows.size, 1)) ?: when (key) {
        Key.OK -> if (selected in radioNames.indices) { val station = selected; provider = Provider.RADIO; goTo(Screen.MUSIC); Action.RadioPlay(station) } else Action.None
        Key.SOFT_LEFT -> { goTo(Screen.RADIOMENU); Action.Redraw } // Options: find, browse, change source
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** Stations found by browsing or searching, and what to say while there are none yet. */
    var radioRes: List<io.github.durkimat.phoneguard.music.RadioItem> = emptyList()
    var radioStatus = ""
    var radioResTitle = "Stations"
    private var browseLevel = 0
    var writeRadio = false

    private val radioBrowseRows: List<String> get() = when (browseLevel) {
        1 -> io.github.durkimat.phoneguard.music.RadioBrowser.genres.map { it.replaceFirstChar { c -> c.uppercase() } }
        2 -> io.github.durkimat.phoneguard.music.RadioBrowser.countries.map { it.first }
        else -> listOf("Popular in the UK", "Genres", "Countries")
    }

    private fun radioBrowseKey(key: Key): Action = move(key, radioBrowseRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (browseLevel) {
            1 -> io.github.durkimat.phoneguard.music.RadioBrowser.genres.getOrNull(selected)?.let { loadRadio("tag", it, it.replaceFirstChar { c -> c.uppercase() }) } ?: Action.None
            2 -> io.github.durkimat.phoneguard.music.RadioBrowser.countries.getOrNull(selected)?.let { loadRadio("country", it.second, it.first) } ?: Action.None
            else -> when (selected) { 0 -> loadRadio("top", "GB", "Popular in the UK"); 1 -> { browseLevel = 1; selected = 0; Action.Redraw }; 2 -> { browseLevel = 2; selected = 0; Action.Redraw }; else -> Action.None }
        }
        Key.SOFT_RIGHT -> { if (browseLevel > 0) { selected = browseLevel - 1; browseLevel = 0 } else leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun loadRadio(kind: String, arg: String, title: String): Action { radioRes = emptyList(); radioStatus = "Loading..."; radioResTitle = title; goTo(Screen.RADIORES); return Action.RadioLoad(kind, arg) }

    private fun radioResKey(key: Key): Action = move(key, maxOf(radioRes.size, 1)) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> radioRes.getOrNull(selected)?.let { provider = Provider.RADIO; goTo(Screen.MUSIC); Action.RadioPlayUrl(it.name, it.url) } ?: Action.None
        Key.STAR -> radioRes.getOrNull(selected)?.let { Action.RadioFav(it.name, it.url) } ?: Action.None
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** The radio station names in preset order, the setting for this mode ("off", "presets", "any") and the preset playing now; the activity keeps them current. */
    var radioNames: List<String> = emptyList()
    var radioMode = "any"
    var radioIndex = -1

    private val musicMenuRows: List<String> get() = (if (radioMode != "off") listOf("Internet Radio") else emptyList()) + listOf("Spotify") + (if (localOn) listOf(MY_MUSIC) else emptyList()) + commonMusicRows

    /** A small symbol for each row of the Music menu: 2 playing, 1 paused, 0 none. */
    val rowMarks: List<Int> get() = if (screen == Screen.MUSICMENU) musicMenuRows.map { r -> when (r) { "Internet Radio" -> provStatus[Provider.RADIO] ?: 0; "Spotify" -> provStatus[Provider.SPOTIFY] ?: 0; MY_MUSIC -> provStatus[Provider.LOCAL] ?: 0; else -> 0 } } else emptyList()

    // the Phone entry and the green key open the dial pad (see the dialler notes in the backlog)
    private fun openPhoneMenu(): Action { dialNumber = ""; dialler = true; enter(Screen.DIAL); return Action.Redraw }


    private fun soundTestKey(key: Key): Action = move(key, io.github.durkimat.phoneguard.SoundTest.routes.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> Action.SoundTest(selected)
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** The apps that look to be running, set by the activity while the Running Apps screen is open. */
    var running: List<RunningApp> = emptyList()

    /**
     * Left key stops the highlighted app; OK switches to it. Where the phone has its own screens for an app (Music for Spotify, the
     * dial pad for the Phone, Messages, Contacts, the Camera, our WhatsApp) OK goes to those, not to the real app.
     */
    private fun runningKey(key: Key): Action = move(key, maxOf(running.size, 1)) ?: when (key) {
        Key.SOFT_LEFT -> running.getOrNull(selected)?.let { Action.KillApp(it.pkg) } ?: Action.None
        Key.OK -> running.getOrNull(selected)?.let { switchTo(it.pkg) } ?: Action.None
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun switchTo(pkg: String): Action = when {
        pkg == io.github.durkimat.phoneguard.music.MusicController.SPOTIFY_PKG && items.any { it.pkg == MUSIC_PKG } -> { provider = Provider.SPOTIFY; goTo(Screen.MUSIC); Action.Redraw }
        pkg == dialerApp -> openPhoneMenu()
        pkg == messagesApp -> openMessages()
        pkg == contactsApp -> openContacts(Screen.HOME)
        pkg in CAMERA_APPS && items.any { it.pkg == CAMERA_PKG } -> Action.OpenCamera
        pkg == "com.whatsapp" && waEnabled -> { goTo(Screen.WHATSAPP); threadWa = true; if (waLinked) Action.WaOpen else Action.Redraw }
        else -> Action.Launch(pkg)
    }

    // ---- Wi-Fi and Bluetooth (the activity fills the lists in while these screens are open)

    var wifiOn = false
    var wifiNets: List<WifiNet> = emptyList()
    var wifiSel: WifiNet? = null
    var wifiShown = true
    var btShown = true
    var dataShown = false
    /** Wi-Fi, Bluetooth and mobile data as the status line shows them: 0 on, not connected; 1 connected; 2 switched off; -1 not available here. */
    var connWifi = 0; var connBt = 0; var connData = -1

    var batteryPct = -1

    private val connectionRows: List<String> get() = listOf(
        "Wi-Fi: " + (if (connWifi == 2) "Off" else "On"), "Bluetooth: " + (if (connBt == 2) "Off" else "On"),
        "Mobile data" + (dataView?.let { ": " + io.github.durkimat.phoneguard.core.DataView.amount(it.left) } ?: ""),
    )

    private fun connectionsKey(key: Key): Action = move(key, connectionRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (selected) {
            0 -> { goTo(Screen.WIFI); Action.WifiLoad }
            1 -> { goTo(Screen.BT); Action.BtLoad }
            else -> { enter(Screen.DATA); Action.DataLoad }
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }
    var btOn = false
    var btDevs: List<BtDev> = emptyList()
    var btSel: BtDev? = null
    var netStatus = ""

    /** ">" connected, "*" saved (or paired), a blank otherwise: the marker comes first so a long name cannot push it off the screen. */
    private fun wifiLabel(n: WifiNet) = (if (n.connected) "> " else if (n.saved) "* " else "  ") + n.ssid
    private fun btLabel(d: BtDev) = (if (d.connected) "> " else if (d.bonded) "* " else "  ") + d.name

    private val wifiNetRows: List<String> get() {
        val n = wifiSel ?: return emptyList()
        return buildList {
            if (n.connected) { /* already connected */ } else if (n.saved) add("Connect") else if (!n.secured) add("Join") else add("Join with password")
            if (n.saved && n.secured) add("Change password")
            if (n.saved) add("Forget")
        }
    }

    private val btDevRows: List<String> get() {
        val d = btSel ?: return emptyList()
        return if (!d.bonded) listOf("Pair") else listOf(if (d.connected) "Disconnect" else "Connect", "Forget")
    }

    private fun wifiKey(key: Key): Action = move(key, rows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> if (selected == 0) Action.WifiToggle else wifiNets.getOrNull(selected - 1)?.let { wifiSel = it; goTo(Screen.WIFINET); Action.Redraw } ?: Action.None
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun wifiNetKey(key: Key): Action = move(key, wifiNetRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> {
            val n = wifiSel
            when (wifiNetRows.getOrNull(selected)) {
                "Connect" -> { leaveTo(Screen.WIFI, 0); if (n != null) Action.WifiConnect(n.id) else Action.Redraw }
                "Join" -> { leaveTo(Screen.WIFI, 0); if (n != null) Action.WifiJoin(n.ssid, "", n.caps, n.id) else Action.Redraw }
                "Join with password", "Change password" -> if (n != null) { startWrite("", Screen.WIFINET, n.ssid); writeField = 1; writeWifi = n; writeMode = 0; Action.Redraw } else Action.None
                "Forget" -> { leaveTo(Screen.WIFI, 0); if (n != null) Action.WifiForget(n.id) else Action.Redraw }
                else -> Action.None
            }
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun btKey(key: Key): Action = move(key, rows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when {
            selected == 0 -> Action.BtToggle
            selected == 1 -> Action.BtSearch
            else -> btDevs.getOrNull(selected - 2)?.let { btSel = it; goTo(Screen.BTDEV); Action.Redraw } ?: Action.None
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun btDevKey(key: Key): Action = move(key, btDevRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> {
            val d = btSel
            when (btDevRows.getOrNull(selected)) {
                "Pair" -> { leaveTo(Screen.BT, 0); if (d != null) Action.BtPair(d.address) else Action.Redraw }
                "Connect" -> { leaveTo(Screen.BT, 0); if (d != null) Action.BtConnect(d.address, true) else Action.Redraw }
                "Disconnect" -> { leaveTo(Screen.BT, 0); if (d != null) Action.BtConnect(d.address, false) else Action.Redraw }
                "Forget" -> { leaveTo(Screen.BT, 0); if (d != null) Action.BtForget(d.address) else Action.Redraw }
                else -> Action.None
            }
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    // ---- the songs copied to the phone (the activity reads them in; see LocalMusic)

    fun providerName(p: Provider): String = when (p) { Provider.RADIO -> "Internet Radio"; Provider.SPOTIFY -> "Spotify"; Provider.LOCAL -> MY_MUSIC }

    var library = io.github.durkimat.phoneguard.core.MusicLibrary()
    var libraryLoaded = false
    var libraryFree = -1L
    /** Whether the mode in force plays the songs on the phone. */
    var localOn = true
    var localKind = io.github.durkimat.phoneguard.core.MusicLibrary.Kind.ARTISTS
        private set
    /** The artist, album or folder whose songs are listed; empty for all songs. */
    private var localGroup = ""

    private val localSongs: List<io.github.durkimat.phoneguard.core.Track> get() = if (localGroup.isEmpty()) library.allSongs else library.songs(localKind, localGroup)

    private val localRows: List<String> get() =
        (if (library.tracks.isEmpty()) emptyList() else listOf("Artists", "Albums", "Playlists", "All songs", "Shuffle all")) + (if (homeOn) listOf(HOME_LIBRARY) else emptyList()) + COPY_MUSIC

    private val localMenuRows: List<String> get() = listOf(COPY_MUSIC, "Change source", "Keys help") + (if ((provStatus[Provider.LOCAL] ?: 0) != 0) listOf("Stop music") else emptyList())

    /** The line under the first screen of the library: how many songs and how much room is left. */
    fun localHint(): String = when {
        !libraryLoaded -> "Looking..."
        library.tracks.isEmpty() -> "No songs yet" + (if (libraryFree >= 0) ", " + io.github.durkimat.phoneguard.core.MusicLibrary.size(libraryFree) + " free" else "")
        else -> io.github.durkimat.phoneguard.core.MusicLibrary.summary(library.tracks.size, libraryFree)
    }

    private fun openLibrary(): Action { goTo(Screen.LOCAL); return Action.LocalLoad }

    private fun copyMusic(): Action = message("Copy music", "Plug into a computer. Tap USB, then File transfer. Put songs in the Music folder.") { Action.UsbTransfer }

    private fun playLocal(songs: List<io.github.durkimat.phoneguard.core.Track>, index: Int, from: String, shuffle: Boolean): Action {
        provider = Provider.LOCAL; goTo(Screen.MUSIC); return Action.LocalPlay(songs, index, from, shuffle)
    }

    private fun localKey(key: Key): Action = move(key, localRows.size) ?: when (key) {
        Key.OK -> when (val r = localRows.getOrNull(selected)) {
            "Artists", "Albums", "Playlists" -> { localKind = io.github.durkimat.phoneguard.core.MusicLibrary.Kind.valueOf(r.uppercase()); goTo(Screen.LOCALNAMES); Action.Redraw }
            "All songs" -> { localGroup = ""; goTo(Screen.LOCALTRACKS); Action.Redraw }
            "Shuffle all" -> playLocal(library.allSongs, library.allSongs.indices.random(), "", true)
            COPY_MUSIC -> copyMusic()
            HOME_LIBRARY -> openHome()
            else -> Action.None
        }
        Key.SOFT_LEFT -> { goTo(Screen.LOCALMENU); Action.Redraw }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun jump(names: List<String>, dir: Int): Action { selected = io.github.durkimat.phoneguard.core.MusicLibrary.jump(names, selected, dir); return Action.Redraw }

    private fun localNamesKey(key: Key): Action {
        val names = library.names(localKind)
        return move(key, maxOf(names.size, 1)) ?: when (key) {
            Key.OK -> names.getOrNull(selected)?.let { localGroup = it; goTo(Screen.LOCALTRACKS); Action.Redraw } ?: Action.None
            Key.POUND -> jump(names, 1)
            Key.STAR -> jump(names, -1)
            Key.SOFT_LEFT -> { goTo(Screen.LOCALMENU); Action.Redraw }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun localTracksKey(key: Key): Action {
        val songs = localSongs
        return move(key, maxOf(songs.size, 1)) ?: when (key) {
            Key.OK -> if (selected in songs.indices) playLocal(songs, selected, if (localGroup.isEmpty()) "" else localKind.name.dropLast(1).lowercase().replaceFirstChar { it.uppercase() } + ": " + localGroup, false) else Action.None
            Key.POUND -> jump(songs.map { it.title }, 1)
            Key.STAR -> jump(songs.map { it.title }, -1)
            Key.SOFT_LEFT -> songs.getOrNull(selected)?.let { Action.LocalDelete(it) } ?: Action.None // Android asks before the file goes
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun localMenuKey(key: Key): Action = move(key, localMenuRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (localMenuRows.getOrNull(selected)) {
            COPY_MUSIC -> copyMusic()
            "Change source" -> openSourcePicker()
            "Keys help" -> openKeysHelp(wayHere.lastOrNull() ?: Screen.MUSIC)
            "Stop music" -> stopMusic(Provider.LOCAL)
            else -> Action.None
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** The list has been read again: keep the highlight on a row that exists. */
    fun libraryRead(read: io.github.durkimat.phoneguard.core.MusicLibrary, free: Long) {
        library = read; libraryFree = free; libraryLoaded = true
        if (screen == Screen.LOCAL || screen == Screen.LOCALNAMES || screen == Screen.LOCALTRACKS) selected = selected.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    }

    // ---- music on a server at home (the activity does the talking; see HomeLibrary)

    /** Whether the mode in force offers it. */
    var homeOn = true
    var homeServers: List<io.github.durkimat.phoneguard.core.DlnaServer> = emptyList()
        private set
    private var homeServer: io.github.durkimat.phoneguard.core.DlnaServer? = null
    /** What is in the folder shown; null while it is being read, or when the server did not answer. */
    private var homeItems: List<io.github.durkimat.phoneguard.core.DlnaItem>? = null
    private var homeBusy = false
    private class HomeAt(val id: String, val title: String, val row: Int, val items: List<io.github.durkimat.phoneguard.core.DlnaItem>)
    private val homePath = ArrayList<HomeAt>()
    /** How copying is going, or how it ended. */
    var homeProgress = ""
        private set
    private var homeCopying = false

    private val homeRows: List<String> get() {
        val list = if (homeServer == null) homeServers.map { it.name }.ifEmpty { listOf(if (homeBusy) "Looking..." else "No servers found") }
        else homeItems?.map { if (it.folder) it.title + " >" else it.title }?.ifEmpty { listOf("Nothing to play here") } ?: listOf(if (homeBusy) "Loading..." else "No answer")
        return list + (if (homeCopying) listOf(STOP_COPYING) else emptyList())
    }

    fun homeHint(): String = homeProgress

    private fun openHome(): Action {
        homeServer = null; homeItems = null; homePath.clear(); homeBusy = true
        if (!homeCopying) homeProgress = ""
        goTo(Screen.HOMELIB); return Action.HomeServers
    }

    fun homeFound(found: List<io.github.durkimat.phoneguard.core.DlnaServer>) {
        homeServers = found
        if (homeServer == null) { homeBusy = false; if (screen == Screen.HOMELIB) selected = selected.coerceIn(0, (rows.size - 1).coerceAtLeast(0)) }
    }

    /** A folder has been read; an answer for one no longer on the screen is dropped. */
    fun homeRead(server: io.github.durkimat.phoneguard.core.DlnaServer, id: String, items: List<io.github.durkimat.phoneguard.core.DlnaItem>?) {
        if (server != homeServer || id != (homePath.lastOrNull()?.id ?: "0")) return
        homeItems = items; homeBusy = false
        if (screen == Screen.HOMELIB) selected = selected.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    }

    fun homeCopied(progress: String, running: Boolean) {
        homeProgress = progress; homeCopying = running
        if (screen == Screen.HOMELIB) selected = selected.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    }

    private fun homeBack(): Action {
        if (homeServer == null) { leave(); return Action.Redraw }
        val at = homePath.removeLastOrNull()
        if (at == null) { selected = homeServers.indexOf(homeServer).coerceAtLeast(0); homeServer = null; homeItems = null; homeBusy = false }
        else { homeItems = at.items; selected = at.row; homeBusy = false }
        return Action.Redraw
    }

    private fun homeKey(key: Key): Action = move(key, homeRows.size) ?: run {
        val server = homeServer
        val items = homeItems.orEmpty()
        val item = items.getOrNull(selected)
        val stop = homeCopying && selected == homeRows.size - 1
        when (key) {
            Key.OK -> when {
                stop -> Action.HomeStopCopy
                server == null -> homeServers.getOrNull(selected)?.let { homeServer = it; homeItems = null; homeBusy = true; homePath.clear(); selected = 0; Action.HomeFolder(it, "0") } ?: Action.None
                item == null -> Action.None
                item.folder -> { homePath.add(HomeAt(item.id, item.title, selected, items)); homeItems = null; homeBusy = true; selected = 0; Action.HomeFolder(server, item.id) }
                else -> {
                    val songs = items.filter { !it.folder }
                    val queue = songs.map { io.github.durkimat.phoneguard.core.Track(-1L - (it.url.hashCode().toLong() and 0x7fffffffL), it.title, it.artist.ifEmpty { io.github.durkimat.phoneguard.core.MusicLibrary.UNKNOWN_ARTIST }, it.album, durationMs = it.durationMs, url = it.url) }
                    playLocal(queue, songs.indexOf(item), "From " + server.name, false)
                }
            }
            Key.SOFT_LEFT -> when {
                server == null -> if (homeBusy) Action.None else openHome()
                item == null -> Action.None
                homeCopying -> { notify("Already copying"); Action.Redraw }
                else -> ask("Copy to phone?", item.title, "No", "Copy") { Action.HomeCopy(server, item) }
            }
            Key.POUND -> jump(if (server == null) homeServers.map { it.name } else items.map { it.title }, 1)
            Key.STAR -> jump(if (server == null) homeServers.map { it.name } else items.map { it.title }, -1)
            Key.SOFT_RIGHT -> homeBack()
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    /** "Change source": the Music menu. Back returns the way it came (or drops back to it when it is already on the way here). */
    private fun openSourcePicker(): Action { goTo(Screen.MUSICMENU); return Action.Redraw }

    private fun openProvider(name: String): Action =
        if (name == MY_MUSIC) { provider = Provider.LOCAL; if ((provStatus[Provider.LOCAL] ?: 0) == 0) openLibrary() else { goTo(Screen.MUSIC); Action.Redraw } }
        else if (name == "Spotify") { provider = Provider.SPOTIFY; if ((provStatus[Provider.SPOTIFY] ?: 0) == 0 && spSignedIn) { goTo(Screen.PLAYLISTS); spStatus = "Loading..."; Action.SpLoad("playlists") } else { goTo(Screen.MUSIC); Action.Redraw } }
        else { provider = Provider.RADIO; goTo(if ((provStatus[Provider.RADIO] ?: 0) == 0 && radioNames.isNotEmpty()) Screen.RADIO else Screen.MUSIC); Action.Redraw }

    private fun musicMenuKey(key: Key): Action = move(key, musicMenuRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (val r = musicMenuRows.getOrNull(selected)) {
            "Internet Radio", "Spotify", MY_MUSIC -> openProvider(r)
            else -> commonMusicRow(r)
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }


    // ---- Clock: alarms, timer, stopwatch, set time. The activity loads the saved state in and saves what the model changes (the callbacks).
    var alarms: List<Alarm> = emptyList()
    var clockPrefs = ClockPrefs()
    var timer = TimerState()
    var stopwatch = Stopwatch()
    /** Alarms may ring in the mode in force (the screens say so when not), and whether "Set time" is offered. */
    var alarmsAllowed = true
    var timeSettable = false
    var onAlarms: (List<Alarm>) -> Unit = {}
    var onClockPrefs: (ClockPrefs) -> Unit = {}
    /** The volume step a new alarm starts with (the companion's default, else 5). */
    var defaultAlarmVol = 5
    /** Plays an alarm tune on a loop at a volume step while it is being chosen; the preview stops when the form is left. */
    var onPreviewLoop: (String, Int) -> Unit = { _, _ -> }
    /** An alarm's volume was changed: the activity shows the volume bar. */
    var onAlarmVolume: (Int) -> Unit = {}
    var onPreviewStop: () -> Unit = {}
    var onTimer: (TimerState) -> Unit = {}
    var onStopwatch: (Stopwatch) -> Unit = {}
    var onSetTime: (Long) -> Boolean = { false }
    /** The tune picked for calls ("ring"), texts ("sms") and WhatsApp ("wa"): a tune id or "stock". The activity saves a pick and plays a preview. */
    var tonePicks: Map<String, String> = emptyMap()
    var onTonePick: (String, String) -> Unit = { _, _ -> }
    var onPreview: (String) -> Unit = {}
    var ringKind = "alarm"; var ringTime = ""; var ringQuiet = false

    /** The power menu: the activity that shows it starts the model here. */
    fun openPowerMenu() { trail.clear(); screen = Screen.POWERMENU; selected = 0 }

    private fun powerMenuKey(key: Key, digit: Int): Action = move(key, 2) ?: when {
        key == Key.OK || key == Key.SOFT_LEFT -> if (selected == 0) Action.PowerOff else Action.PowerRestart
        key == Key.DIGIT && digit == 1 -> Action.PowerOff
        key == Key.DIGIT && digit == 2 -> Action.PowerRestart
        key == Key.SOFT_RIGHT || key == Key.END -> Action.PowerClose
        else -> Action.None
    }

    fun setRing(kind: String, time: String, quiet: Boolean) {
        ringKind = kind; ringTime = time; ringQuiet = quiet
        if (screen != Screen.RING) { trail.clear(); screen = Screen.RING; selected = 0 }
    }

    /** Where the clock sits on the home screen, for the keypad highlight and a touch. */
    /** The clock with what goes with it, the alarm line and the date, in one box as wide as the others. */
    fun clockTarget(): HomeTarget { val y = clockY(homeTitled); return HomeTarget("clock", 8f, y - 100f, 472f, maxOf(dateY(homeTitled, true), dateY(homeTitled, false)) + 11f) }

    fun openTimer(): Action { enter(Screen.TIMER); return Action.Redraw }

    fun openClock(): Action { enter(Screen.CLOCK); return Action.Redraw }

    private val clockRows: List<String> get() = buildList {
        add("Alarms"); add("Timer"); add("Stopwatch")
        if (timeSettable) add("Set time") // hidden, not greyed, where the clock comes from the network
    }

    private fun openClockEntry(name: String?): Action = when (name) {
        "Alarms" -> { enter(Screen.ALARMS); if (!alarmsAllowed) notify("Alarms are off in this mode"); Action.Redraw }
        "Timer" -> { enter(Screen.TIMER); Action.Redraw }
        "Stopwatch" -> { enter(Screen.STOPWATCH); Action.Redraw }
        "Set time", "Set time: from network" -> if (timeSettable) { pushForm(setTimeForm()); Action.Redraw } else { notify("Time is set from the network"); Action.Redraw }
        else -> Action.None
    }

    private fun clockKey(key: Key): Action {
        val r = clockRows
        return move(key, r.size) ?: when (key) {
            Key.OK, Key.SOFT_LEFT -> openClockEntry(r.getOrNull(selected))
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private val alarmRows: List<String> get() = alarms.map { AlarmMath.row(it) } + (if (alarms.size < AlarmMath.MAX_ALARMS) listOf("Add alarm") else emptyList())

    private fun alarmsKey(key: Key): Action {
        val n = alarmRows.size
        return move(key, n) ?: when (key) {
            Key.OK, Key.SOFT_LEFT -> {
                val a = alarms.getOrNull(selected) ?: Alarm(AlarmMath.freeId(alarms), 7, 0, vol = defaultAlarmVol)
                if (a.id == 0) Action.None else { pushForm(alarmForm(a, alarms.none { it.id == a.id })); Action.Redraw }
            }
            Key.POUND -> { // switch the chosen alarm on or off without opening it
                val a = alarms.getOrNull(selected) ?: return Action.None
                saveAlarm(a.copy(on = !a.on), false); Action.Redraw
            }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun saveAlarm(a: Alarm, announce: Boolean) {
        alarms = (alarms.filter { it.id != a.id } + a).sortedBy { it.id }.take(AlarmMath.MAX_ALARMS)
        onAlarms(alarms)
        if (announce || a.on) AlarmMath.next(a, System.currentTimeMillis(), zone)?.let { if (a.on && announce) notify("Rings " + AlarmMath.until(it - System.currentTimeMillis())) }
    }

    private fun alarmForm(a0: Alarm, isNew: Boolean): Form {
        var a = a0.let { if (it.vol == 0) it.copy(vol = clockPrefs.volume, gradual = it.gradual || clockPrefs.crescendo) else it } // an alarm saved before volumes were per alarm takes the old shared setting
        val rows: () -> List<FormRow> = {
            buildList {
                add(FormRow("Alarm", { if (a.on) "On" else "Off" }, onStep = { _, _ -> a = a.copy(on = !a.on) }, okStep = true))
                add(FormRow("Hour", { "%02d".format(a.hour) }, onStep = { d, big -> a = a.copy(hour = ((a.hour + d * (if (big) 6 else 1)) % 24 + 24) % 24) }))
                add(FormRow("Minute", { "%02d".format(a.minute) }, onStep = { d, big -> a = a.copy(minute = ((a.minute + d * (if (big) 10 else 1)) % 60 + 60) % 60) }))
                AlarmMath.dayNames.forEachIndexed { i, n ->
                    add(FormRow(n, { if (a.days and (1 shl i) != 0) "On" else "-" }, onStep = { _, _ -> a = a.copy(days = a.days xor (1 shl i)) }, okStep = true))
                }
                add(FormRow("Repeat", { AlarmMath.daysLabel(a.days) }, onStep = { d, _ ->
                    val presets = listOf(0, AlarmMath.WEEKDAYS, AlarmMath.WEEKEND, AlarmMath.EVERY)
                    val i = presets.indexOf(a.days).let { if (it < 0) (if (d > 0) -1 else 0) else it }
                    a = a.copy(days = presets[((i + d) % presets.size + presets.size) % presets.size])
                }))
                add(FormRow("Sound", { Tones.byId(a.tone).name }, onStep = { d, _ ->
                    val i = Tones.all.indexOfFirst { it.id == a.tone }.coerceAtLeast(0)
                    a = a.copy(tone = Tones.all[((i + d) % Tones.all.size + Tones.all.size) % Tones.all.size].id); onPreviewLoop(a.tone, a.vol)
                }))
                add(FormRow("Volume", { "#".repeat(a.vol) + "-".repeat(AlarmMath.MAX_VOLUME - a.vol) }, onStep = { d, _ ->
                    a = a.copy(vol = (a.vol + d).coerceIn(1, AlarmMath.MAX_VOLUME)); onPreviewLoop(a.tone, a.vol); onAlarmVolume(a.vol)
                }))
                add(FormRow("Gradual", { if (a.gradual) "Starts quiet, gets louder" else "Off" }, onStep = { _, _ -> a = a.copy(gradual = !a.gradual) }, okStep = true))
                if (!isNew) add(FormRow("Delete this alarm", run = { ask("Delete alarm?", "%02d:%02d".format(a.hour, a.minute), "No, keep it", "Yes, delete it") { alarms = alarms.filter { it.id != a.id }; onAlarms(alarms); leave(); Action.Redraw } }))
            }
        }
        return Form(if (isNew) "New alarm" else "Alarm", "Save", rows) { saveAlarm(a.copy(on = a.on || isNew), true); leave(); Action.Redraw }
    }

    /** The voice of the phone's own tunes ("classic" or "soft"); the activity saves it, rewrites the saved ringtone and text tone and plays a sample. */
    var toneStyle = "classic"
    var onToneStyle: (String) -> Unit = {}

    /** What the Sound screens show: the ringer (0 ring, 2 vibrate, 3 silent), why it cannot be changed (the mode's words, or null), and the four volumes as current and maximum step. */
    class SoundInfo(val ringer: Int, val lockedBy: String?, val vols: List<Vol>, val vibrate: List<Boolean> = listOf(true, true))
    /** One volume bar: the step it is on (0..[steps]) and how many of its [cells] are filled; one key press is one step. */
    class Vol(val pos: Int, val steps: Int, val bars: Int, val cells: Int)
    var soundInfo: () -> SoundInfo = { SoundInfo(0, null, List(4) { Vol(3, 7, 3, 7) }) }
    var onRinger: (Int) -> Unit = {}
    /** Sound > Calls (0) and Sound > Messages (1): the Vibrate setting. */
    var onVibrate: (Int, Boolean) -> Unit = { _, _ -> }
    /** Lets a form row ask the activity to carry out an action (saving a setting). */
    var onDo: (Action) -> Unit = {}
    /** Sets volume [which] (0 ringtone, 1 messages, 2 media, 3 phone call) to a step and plays a sample on that channel. */
    var onVolume: (Int, Int) -> Unit = { _, _ -> }

    private fun ringerForm(): Form {
        val choices = listOf(0 to "Ring", 2 to "Vibrate", 3 to "Silent") // what vibrates with Ring or Vibrate: the Vibrate settings under Calls and Messages
        return Form("Ringer mode", "Done", {
            val si = soundInfo()
            choices.map { (i, n) ->
                FormRow(n, { if (si.ringer == i) "(x)" else "( )" }, onStep = { _, _ -> pick(i) }, okStep = true)
            } + FormRow(if (si.lockedBy != null) "Set by the mode" else "Alarms ring in Silent.", run = { if (si.lockedBy != null) notify(si.lockedBy) ; Action.Redraw })
        }) { leave(); Action.Redraw }
    }
    private fun pick(i: Int) { val si = soundInfo(); if (si.lockedBy != null) notify(si.lockedBy) else onRinger(i) }

    private val volumeBars: (Int) -> String = { i -> val v = soundInfo().vols[i]; "#".repeat(v.bars) + "-".repeat((v.cells - v.bars).coerceAtLeast(0)) }
    private fun volumeRow(label: String, i: Int) = FormRow(label, { volumeBars(i) },
        onStep = { d, _ -> val v = soundInfo().vols[i]; onVolume(i, (v.pos + Integer.signum(d)).coerceIn(0, v.steps)) })

    /** One volume on a screen of its own (Media volume, Call volume). */
    /**
     * The screen's brightness: left to the light sensor ([adaptive], offered only where there is one) or set in
     * [BRIGHTNESS_STEPS] steps. Read from the phone and written to it at once, as the volumes are.
     */
    var hasLightSensor = false
    var adaptive: () -> Boolean = { false }
    var onAdaptive: (Boolean) -> Unit = {}
    var brightness: () -> Int = { BRIGHTNESS_STEPS }
    var onBrightness: (Int) -> Unit = {}
    private fun brightnessForm(): Form = Form("Brightness", "Done", {
        val auto = hasLightSensor && adaptive()
        listOfNotNull(
            if (hasLightSensor) FormRow("Adaptive", { if (adaptive()) "On" else "Off" }, onStep = { _, _ -> onAdaptive(!adaptive()) }, okStep = true) else null,
            // a level set by hand means nothing while the sensor is in charge
            if (auto) null else FormRow("Level", { "${brightness()} of $BRIGHTNESS_STEPS" }, onStep = { d, _ -> onBrightness((brightness() + d).coerceIn(1, BRIGHTNESS_STEPS)) }),
        )
    }) { leave(); Action.Redraw }

    private fun singleVolumeForm(title: String, i: Int): Form = Form(title, "Done", { listOf(volumeRow("Volume", i)) }) { leave(); Action.Redraw }

    /** A message service with a tone of its own in Sound > Messages: its id (the tone slot), the name shown, and whether it is on. One entry per service: a later one (Signal) is one more line here. */
    class ChatService(val id: String, val label: String, val enabled: (LauncherModel) -> Boolean)
    private val chatServices = listOf(ChatService("sms", "Text") { true }, ChatService("wa", "WhatsApp") { it.waEnabled })

    private fun toneRow(label: String, slot: String): FormRow {
        val opts = listOf("stock") + Tones.all.map { it.id }
        return FormRow(label, { tonePicks[slot]?.takeIf { it != "stock" }?.let { Tones.byId(it).name } ?: "Phone's own" }, onStep = { d, _ ->
            val i = opts.indexOf(tonePicks[slot] ?: "stock").coerceAtLeast(0)
            val n = opts[((i + d) % opts.size + opts.size) % opts.size]
            tonePicks = tonePicks + (slot to n); onTonePick(slot, n); onPreview(n)
        })
    }
    private fun vibrateRow(kind: Int) = FormRow("Vibrate", { if (soundInfo().vibrate.getOrElse(kind) { true }) "On" else "Off" },
        onStep = { _, _ -> onVibrate(kind, !soundInfo().vibrate.getOrElse(kind) { true }) }, okStep = true)

    /** Sound > Calls: the tune, its volume, whether it vibrates, the Speaker button in the call menu, and the style the tunes are played in. (Labels are short: a row is about 22 characters wide.) */
    private fun callsForm(): Form {
        val style = FormRow("Style", { Tones.Style.of(toneStyle).label }, onStep = { _, _ ->
            toneStyle = if (toneStyle == Tones.Style.SOFT.id) Tones.Style.CLASSIC.id else Tones.Style.SOFT.id; onToneStyle(toneStyle)
        }, okStep = true)
        val speaker = FormRow("Speaker button", { if (speakerShown) "Show" else "Hide" },
            onStep = { _, _ -> speakerShown = !speakerShown; onDo(Action.SaveSpeaker(speakerShown)) }, okStep = true)
        return Form("Calls", "Done", { listOf(toneRow("Ringtone", "ring"), volumeRow("Volume", 0), vibrateRow(0), speaker, style) }) { leave(); Action.Redraw }
    }

    /** Sound > Messages: the text and WhatsApp tones, the volume and whether they vibrate. */
    private fun messagesForm(): Form =
        Form("Messages", "Done", { chatServices.filter { it.enabled(this) }.map { toneRow(it.label, it.id) } + listOf(volumeRow("Volume", 1), vibrateRow(1)) }) { leave(); Action.Redraw }

    private fun setTimeForm(): Form {
        var at = java.time.ZonedDateTime.now(zone).withSecond(0).withNano(0)
        val rows: () -> List<FormRow> = {
            listOf(
                FormRow("Date", { Cal.dayName(at.toLocalDate()) + " " + at.dayOfMonth + " " + Cal.monthName(at.monthValue).take(3) + " " + at.year }, onStep = { d, big -> at = at.plusDays(d * (if (big) 7L else 1L)) }),
                FormRow("Hour", { "%02d".format(at.hour) }, onStep = { d, big -> at = at.withHour(((at.hour + d * (if (big) 6 else 1)) % 24 + 24) % 24) }),
                FormRow("Minute", { "%02d".format(at.minute) }, onStep = { d, big -> at = at.withMinute(((at.minute + d * (if (big) 10 else 1)) % 60 + 60) % 60) }),
            )
        }
        return Form("Set time", "Set", rows) {
            val ok = onSetTime(at.toInstant().toEpochMilli())
            leave(); notify(if (ok) "Time set" else "This phone can't change the time"); Action.Redraw
        }
    }

    private fun timerKey(key: Key, digit: Int, nowMs: Long): Action {
        val t = timer
        val idle = !t.running && !t.paused
        fun set(n: TimerState) { timer = n; onTimer(n) }
        return when (key) {
            Key.OK, Key.SOFT_LEFT -> { set(if (t.running) t.pause(nowMs) else t.start(nowMs)); Action.Redraw }
            Key.UP -> { if (idle) set(t.copy(length = (t.length + 60).coerceAtMost(99 * 3600))); Action.Redraw }
            Key.DOWN -> { if (idle) set(t.copy(length = (t.length - 60).coerceAtLeast(10))); Action.Redraw }
            Key.RIGHT -> { if (idle) set(t.copy(length = (t.length + 10).coerceAtMost(99 * 3600))); Action.Redraw }
            Key.LEFT -> { if (idle) set(t.copy(length = (t.length - 10).coerceAtLeast(10))); Action.Redraw }
            Key.DIGIT -> { if (idle) set(t.copy(length = (if (digit == 0) 10 else digit) * 60)); Action.Redraw }
            Key.STAR -> { if (!idle) set(t.reset()); Action.Redraw }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw } // a running timer carries on
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun stopwatchKey(key: Key, nowMs: Long): Action {
        fun set(n: Stopwatch) { stopwatch = n; onStopwatch(n) }
        return when (key) {
            Key.OK, Key.SOFT_LEFT -> { set(stopwatch.toggle(nowMs)); Action.Redraw }
            Key.DOWN, Key.POUND -> { set(stopwatch.lap(nowMs)); Action.Redraw }
            Key.STAR -> { if (!stopwatch.running) set(Stopwatch()); Action.Redraw }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun ringKey(key: Key): Action = when (key) {
        Key.SOFT_RIGHT, Key.END -> Action.AlarmStop
        else -> if (ringKind == "timer" || ringKind == "ring") Action.AlarmStop else Action.AlarmSnooze // any other key quiets it: the ringing must never be left with nothing to press
    }

    // ---- "Navigate": type or speak a place, pick it, see the ways to get there (the Worker's /api/geo calls; docs/where-to-protocol.md)
    var whereResults: List<io.github.durkimat.phoneguard.where.Place> = emptyList()
        private set
    var whereRows: List<io.github.durkimat.phoneguard.where.JourneyRow> = emptyList()
        private set
    var whereLegs: List<io.github.durkimat.phoneguard.where.Leg> = emptyList()
        private set
    var wherePlace: io.github.durkimat.phoneguard.where.Place? = null
        private set
    var whereJourney: io.github.durkimat.phoneguard.where.Journey? = null
        private set
    private var whereWalk: io.github.durkimat.phoneguard.where.Plan? = null
    /** The leg the map is looking at (Left and Right step through the legs). */
    var whereMapLeg = 0
        private set
    /** The pieces of the route to draw, the leg in focus marked. */
    val whereMapSegments: List<io.github.durkimat.phoneguard.where.MapSeg> get() = io.github.durkimat.phoneguard.where.MapPicture.segments(whereLegs, whereMapLeg)
    /** The child's dot and which way the phone faces (set by the activity while the map is open); null until there is a fix. */
    var whereDot: Pair<Double, Double>? = null
        private set
    var whereHeading: Float? = null
        private set
    fun setWhereFix(lat: Double?, lon: Double?, heading: Float?) { if (lat != null && lon != null) whereDot = lat to lon; if (heading != null) whereHeading = heading }
    fun clearWhereFix() { whereDot = null; whereHeading = null }
    /** Debug builds only: true while a made-up journey is shown, so the real position tracker stays off. */
    var whereDemo = false
        private set
    /** Debug builds only: puts the made-up journey ([io.github.durkimat.phoneguard.where.WhereDemo]) on the map. */
    fun loadWhereDemo() {
        val plan = io.github.durkimat.phoneguard.where.Where.parsePlan(io.github.durkimat.phoneguard.where.WhereDemo.PLAN_JSON)
        wherePlace = io.github.durkimat.phoneguard.where.WhereDemo.PLACE; whereWalk = plan; whereFrom = "home"
        whereRows = io.github.durkimat.phoneguard.where.Where.journeyRows(plan, java.time.ZoneId.of("UTC"))
        whereJourney = plan.options[0]; whereLegs = plan.options[0].legs; whereMapLeg = 1; whereZoom = 0; whereDemo = true; clearWhereFix()
        screen = Screen.WHEREMAP
    }
    /** True when the dot is more than about 100 m from the route being shown. */
    val whereOffRoute: Boolean get() = whereDot?.let { d -> io.github.durkimat.phoneguard.where.WhereGeo.offRoute(d.first, d.second, io.github.durkimat.phoneguard.where.MapPicture.allPoints(whereMapSegments)) } == true
    /** The words under the map: the leg in focus, or the off-route notice, or that there is no position. */
    val whereMapCaption: String get() = if (whereOffRoute) "Off route: OK to re-plan" else whereLegs.getOrNull(whereMapLeg)?.let { io.github.durkimat.phoneguard.where.Where.legLine(it) } ?: ""
    private var whereQuery = ""
    /** The places picked before (newest first), read when "Navigate" opens; set by the activity. */
    var whereRecentsLoader: () -> List<io.github.durkimat.phoneguard.where.Place> = { emptyList() }
    /** True while the places list shows the recent places (first row "Search for a place...") instead of search results. */
    var whereRecent = false
        private set
    /** The map picture's fit, and the tiles it needs. */
    /** How far the map is zoomed: 0 shows the whole route, each step in doubles the scale (keys 3 in and 9 out; 6 shows the whole route again). */
    var whereZoom = 0
        private set
    val whereMapFit: io.github.durkimat.phoneguard.where.MapFit? get() = io.github.durkimat.phoneguard.where.MapPicture.fit(whereMapSegments, whereDot, whereZoom)
    /** The spot the edge arrow points at: the end of the leg being looked at (the next stop, or the destination on the last leg). */
    val whereMapTarget: Pair<Double, Double>? get() = whereMapSegments.firstOrNull { it.current }?.points?.lastOrNull() ?: whereMapSegments.lastOrNull()?.points?.lastOrNull()
    val whereMapTiles: List<io.github.durkimat.phoneguard.where.Tile> get() = if (screen == Screen.WHEREMAP) whereMapFit?.tiles().orEmpty() else emptyList()
    /** What the list says when it is empty ("Searching...", "No places found", "Connect first"...), and where the way starts from ("my position" or "home"). */
    var whereStatus = ""
    var whereFrom = ""
    /** Where a search by kind of place looked: "from last known position", "near home", "near Hatfield"; empty when the phone had a current fix. Shown under the list. */
    var whereNear = ""
        private set
    /** The kind of place asked for when there was no position: said again once the child names a town. */
    private var whereTownFor = ""

    /** The short kind line drawn under each name in the places list (empty where the Worker sent none). */
    val rowSubs: List<String> get() = if (screen == Screen.WHEREPLACES) (if (whereRecent) listOf("") else emptyList()) + whereResults.map { io.github.durkimat.phoneguard.where.Where.placeSub(it) } else emptyList()
    /** Detail pages are for places found by kind in this search; the recent places go straight to the ways there. */
    private fun hasDetail(p: io.github.durkimat.phoneguard.where.Place?) = p != null && p.kind == "poi" && !whereRecent

    /** Opens "Navigate" with the words already typed (a spoken "navigate to ..."); the child still picks the place. */
    fun openWhere(text: String): Action = whereStart(text)

    /** A spoken "navigate to X": the search runs at once and the places are listed; the child still picks the place. */
    fun searchWhere(text: String): Action {
        whereRecent = false; whereQuery = text; whereResults = emptyList(); whereStatus = "Searching..."; goTo(Screen.WHEREPLACES)
        return Action.WhereSearch(text)
    }

    private fun whereStart(text: String): Action {
        if (text.isEmpty()) {
            val recents = whereRecentsLoader()
            if (recents.isNotEmpty()) { whereRecent = true; whereResults = recents; whereStatus = ""; goTo(Screen.WHEREPLACES, 1.coerceAtMost(recents.size)); return Action.Redraw }
        }
        return whereWrite(text)
    }

    private fun whereWrite(text: String): Action {
        whereRecent = false
        startWrite("", Screen.MENU); writeField = 1; writeHead = "Navigate"
        writeText = text; cursor = text.length
        writeDone = { q ->
            if (q.length < 2) { notice = "Type at least two letters"; whereStart(q) }
            else { whereRecent = false; whereQuery = q; whereResults = emptyList(); whereStatus = "Searching..."; goTo(Screen.WHEREPLACES); Action.WhereSearch(q) }
        }
        return Action.Redraw
    }

    /** Under the places list: the distance and kind of the highlighted place. */
    val wherePlaceNote: String get() = if (screen == Screen.WHEREPLACES) whereResults.getOrNull(selected - (if (whereRecent) 1 else 0))?.let { p -> listOf(io.github.durkimat.phoneguard.where.Where.placeNote(p), if (p.kind == "poi") whereNear else "").filter { it.isNotEmpty() }.joinToString("  ") }.orEmpty() else ""

    /** The places Worker answered (or why it could not). */
    fun setWherePlaces(list: List<io.github.durkimat.phoneguard.where.Place>, status: String, near: String = "") { whereResults = io.github.durkimat.phoneguard.where.Where.nearestFirst(list); whereStatus = if (list.isEmpty()) status else ""; whereNear = near; selected = 0 }

    /** The Worker needs a position to look for a kind of place and the phone has none: ask for a town, then look around it ([Action.WhereTown]). */
    fun askWhereTown(query: String) {
        if (screen == Screen.WHEREPLACES) leave() // the question replaces the empty results
        whereTownFor = query; whereRecent = false
        startWrite("", Screen.MENU); writeField = 1; writeHead = "Which town?"; writeText = ""; cursor = 0
        writeDone = { t -> if (t.length < 2) { notice = "Type at least two letters"; askWhereTown(query); Action.Redraw } else { whereResults = emptyList(); whereStatus = "Searching..."; whereNear = ""; goTo(Screen.WHEREPLACES); Action.WhereTown(t, whereTownFor) } }
    }

    /** The ways to [to] arrived; [from] says where they start. */
    fun setWherePlan(plan: io.github.durkimat.phoneguard.where.Plan?, from: String, status: String) {
        whereFrom = from; whereWalk = plan
        whereRows = if (plan == null) emptyList() else io.github.durkimat.phoneguard.where.Where.journeyRows(plan)
        whereStatus = if (whereRows.isEmpty()) status.ifEmpty { "No way found" } else ""
        if (screen == Screen.WHEREJOURNEYS) selected = 0
    }

    private fun whereKey(key: Key, digit: Int = -1): Action {
        if (screen == Screen.WHEREMAP) return when (key) {
            Key.DIGIT -> when (digit) {
                9 -> { whereZoom = (whereZoom - 1).coerceAtLeast(io.github.durkimat.phoneguard.where.MapFit.ZOOM_OUT); Action.Redraw }
                3 -> { whereZoom = (whereZoom + 1).coerceAtMost(io.github.durkimat.phoneguard.where.MapFit.ZOOM_IN); Action.Redraw }
                6 -> { whereZoom = 0; Action.Redraw }
                else -> Action.None
            }
            Key.LEFT, Key.UP -> { whereMapLeg = (whereMapLeg - 1).coerceAtLeast(0); Action.Redraw }
            Key.RIGHT, Key.DOWN -> { whereMapLeg = (whereMapLeg + 1).coerceAtMost((whereLegs.size - 1).coerceAtLeast(0)); Action.Redraw }
            Key.OK -> { val p = wherePlace; if (whereOffRoute && p != null) { whereRows = emptyList(); whereStatus = "Finding the way..."; goTo(Screen.WHEREJOURNEYS); Action.WhereRoute(p) } else { leaveTo(Screen.WHERELEGS, whereMapLeg); Action.Redraw } }
            Key.SOFT_LEFT, Key.SOFT_RIGHT -> { leaveTo(Screen.WHERELEGS, whereMapLeg); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
        val size = when (screen) { Screen.WHEREPLACES -> whereResults.size + (if (whereRecent) 1 else 0); Screen.WHEREJOURNEYS -> whereRows.size; Screen.WHEREDETAIL -> rows.size; else -> whereLegs.size }
        return move(key, size) ?: when (screen) {
            Screen.WHEREPLACES -> when (key) {
                Key.OK, Key.SOFT_LEFT -> if (whereRecent && selected == 0) whereWrite("") else whereResults.getOrNull(selected - (if (whereRecent) 1 else 0))?.let { p ->
                    wherePlace = p
                    if (hasDetail(p)) { goTo(Screen.WHEREDETAIL); Action.Redraw }
                    else { whereRows = emptyList(); whereStatus = "Finding the way..."; goTo(Screen.WHEREJOURNEYS); Action.WhereRoute(p) }
                } ?: Action.None
                Key.SOFT_RIGHT -> { val typed = !whereRecent; leave(); if (typed) whereWrite(whereQuery) else Action.Redraw } // results retrace to the typing box; recent places were opened directly
                Key.END -> { goHome(); Action.Redraw }
                else -> Action.None
            }
            Screen.WHEREDETAIL -> when (key) {
                Key.OK, Key.SOFT_LEFT -> wherePlace?.let { p -> whereRows = emptyList(); whereStatus = "Finding the way..."; goTo(Screen.WHEREJOURNEYS); Action.WhereRoute(p) } ?: Action.None
                Key.SOFT_RIGHT -> { leave(); Action.Redraw }
                Key.END -> { goHome(); Action.Redraw }
                else -> Action.None
            }
            Screen.WHEREJOURNEYS -> when (key) {
                Key.OK, Key.SOFT_LEFT -> whereRows.getOrNull(selected)?.let { row ->
                    val place = wherePlace
                    if (row.action != io.github.durkimat.phoneguard.where.RowAction.OPEN && place != null) {
                        val t = if (row.action == io.github.durkimat.phoneguard.where.RowAction.LATER) whereWalk?.let { io.github.durkimat.phoneguard.where.Where.laterTime(it) } else io.github.durkimat.phoneguard.where.Where.tomorrowMorning(java.time.Instant.ofEpochMilli(nowMs()))
                        whereRows = emptyList(); whereStatus = "Finding the way..."; selected = 0
                        return Action.WhereRoute(place, t)
                    }
                    whereJourney = row.journey
                    whereLegs = row.journey?.legs ?: whereWalk?.let { listOf(io.github.durkimat.phoneguard.where.Leg("walk", "", "", "", wherePlace?.name.orEmpty(), "", "", it.walkMinutes ?: 0, false, it.walkPoints)) }.orEmpty()
                    goTo(Screen.WHERELEGS); Action.Redraw
                } ?: Action.None
                Key.SOFT_RIGHT -> { leave(); Action.Redraw }
                Key.END -> { goHome(); Action.Redraw }
                else -> Action.None
            }
            else -> when (key) { // the legs of one journey
                Key.OK, Key.SOFT_LEFT -> { whereMapLeg = selected.coerceIn(0, (whereLegs.size - 1).coerceAtLeast(0)); whereZoom = 0; goTo(Screen.WHEREMAP); Action.Redraw }
                Key.SOFT_RIGHT -> { leave(); Action.Redraw }
                Key.END -> { goHome(); Action.Redraw }
                else -> Action.None
            }
        }
    }

    private fun startSearch(): Action { startWrite("", Screen.SPOTIFYMENU); writeField = 1; writeSearch = true; return Action.Redraw }

    /** The Spotify lists: OK plays the playlist or result, or moves playback to the device. */
    private fun spListKey(key: Key): Action {
        val size = when (screen) { Screen.PLAYLISTS -> spPlaylists.size; Screen.SEARCHRES -> spResults.size; else -> spDevices.size }
        // on Playlists the left key is Options (the Spotify menu, with the highlighted playlist's Download row); the right key is only ever Back
        if (screen == Screen.PLAYLISTS && key == Key.SOFT_LEFT) {
            menuPlaylist = spPlaylists.getOrNull(selected); goTo(Screen.SPOTIFYMENU); return Action.Redraw
        }
        return move(key, size) ?: when (key) {
            Key.OK, Key.SOFT_LEFT -> when (screen) {
                Screen.PLAYLISTS -> spPlaylists.getOrNull(selected)?.let { provider = Provider.SPOTIFY; goTo(Screen.MUSIC); Action.SpPlay(it.uri) } ?: Action.None
                Screen.SEARCHRES -> spResults.getOrNull(selected)?.let { provider = Provider.SPOTIFY; goTo(Screen.MUSIC); Action.SpPlay(it.uri) } ?: Action.None
                else -> spDevices.getOrNull(selected)?.let { provider = Provider.SPOTIFY; goTo(Screen.MUSIC); Action.SpTransfer(it.id, it.name) } ?: Action.None
            }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.STAR -> if (screen != Screen.PLAYLISTS) Action.None else spPlaylists.getOrNull(selected)?.let { sel ->
                if (sel.uri in spOffline) { notice = "Remove the download to unpin"; Action.Redraw }
                else when (val t = io.github.durkimat.phoneguard.music.PlaylistOrder.toggle(spPins, sel.uri)) {
                    null -> { notice = "Pin list is full"; Action.Redraw }
                    else -> { spPins = t.first; setPlaylists(spRaw); notice = if (t.second) "Pinned" else "Unpinned"; Action.SpPin(sel.uri, t.second) }
                }
            } ?: Action.None
            Key.POUND -> if (screen != Screen.PLAYLISTS) Action.None else spPlaylists.getOrNull(selected)?.let { offlineAction(it) } ?: Action.None
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    /** About phone, as the activity last saw it. */
    var about: AboutInfo? = null
        private set

    /** The activity's latest facts for About phone (again while the screen is up, so a download's progress moves). */
    fun showAbout(info: AboutInfo? = about) {
        about = info
        if (screen != Screen.ABOUT) return
        pageHead = if (info == null) "Phone Guard" else "Phone Guard ${info.version}"
        pageBody = info?.body.orEmpty()
        if (scroll > 0 && scroll >= wrapper(pageBody).size) scroll = 0
    }

    private fun aboutKey(key: Key): Action {
        val lines = wrapper(pageBody).size
        return when (key) {
            Key.DOWN -> if (scroll + pageLines < lines) { scroll += pageLines; Action.Redraw } else Action.None
            Key.UP -> if (scroll > 0) { scroll = (scroll - pageLines).coerceAtLeast(0); Action.Redraw } else Action.None
            Key.OK, Key.SOFT_LEFT -> {
                val a = about
                if (a == null || !a.canCheck || a.checking) Action.None else { showAbout(a.copy(checking = true)); scroll = 0; Action.CheckNow }
            }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun batteryKey(key: Key): Action {
        when (key) {
            Key.SOFT_RIGHT, Key.OK, Key.SOFT_LEFT -> leave()
            Key.END -> goHome()
            else -> return Action.None
        }
        return Action.Redraw
    }

    private fun weatherKey(key: Key): Action {
        when (key) {
            Key.SOFT_RIGHT, Key.OK, Key.SOFT_LEFT -> leave()
            Key.END -> goHome()
            else -> return Action.None
        }
        return Action.Redraw
    }

    private fun gameHelp(key: Key, digit: Int): Action {
        when (key) {
            Key.OK, Key.SOFT_LEFT -> startGame(helpGame)
            Key.DIGIT -> if (digit == 5) startGame(helpGame) else return Action.None
            Key.SOFT_RIGHT -> leave()
            Key.END -> goHome()
            else -> return Action.None
        }
        return Action.Redraw
    }

    private fun startGame(n: Int) {
        when (n) {
            0 -> { snake.reset(); goTo(Screen.SNAKE) }
            1 -> { pairs.reset(); goTo(Screen.PAIRS) }
            2 -> { shooter.reset(); goTo(Screen.SHOOTER) }
            else -> { seeds.reset(); goTo(Screen.SEEDS) }
        }
    }

    private fun gameList(key: Key): Action = move(key, 4) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> { helpGame = selected; goTo(Screen.GAMEHELP, selected); Action.Redraw }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** Arrows or 2, 4, 6, 8 steer; OK or the left key starts and pauses; the right key leaves. */
    private fun snakeKey(key: Key, digit: Int): Action {
        when (key) {
            Key.UP -> snake.steer(0)
            Key.RIGHT -> snake.steer(1)
            Key.DOWN -> snake.steer(2)
            Key.LEFT -> snake.steer(3)
            Key.DIGIT -> when (digit) { 2 -> snake.steer(0); 6 -> snake.steer(1); 8 -> snake.steer(2); 4 -> snake.steer(3); 5 -> snake.toggle() }
            Key.OK, Key.SOFT_LEFT -> snake.toggle()
            Key.SOFT_RIGHT -> { snake.reset(); leave() }
            Key.END -> { snake.reset(); goHome() }
            else -> return Action.None
        }
        if (snake.score > snakeBest) snakeBest = snake.score
        return Action.Redraw
    }

    private fun pairsKey(key: Key, digit: Int): Action {
        when (key) {
            Key.UP -> pairs.move(0, -1); Key.DOWN -> pairs.move(0, 1); Key.LEFT -> pairs.move(-1, 0); Key.RIGHT -> pairs.move(1, 0)
            Key.DIGIT -> when (digit) { 2 -> pairs.move(0, -1); 8 -> pairs.move(0, 1); 4 -> pairs.move(-1, 0); 6 -> pairs.move(1, 0); 5 -> pairsPick() }
            Key.OK, Key.SOFT_LEFT -> if (pairs.won) pairs.reset() else pairsPick()
            Key.SOFT_RIGHT -> leave()
            Key.END -> goHome()
            else -> return Action.None
        }
        return Action.Redraw
    }

    private fun pairsPick() { pairs.pick(); if (pairs.won && (pairsBest == 0 || pairs.moves < pairsBest)) pairsBest = pairs.moves }

    /** The directions a key means in the blaster: the arrows and 2 4 6 8, and 1 3 7 9 for the diagonals. */
    private fun shotDirs(key: Key, digit: Int): List<Int> = when (key) {
        Key.UP -> listOf(0); Key.RIGHT -> listOf(1); Key.DOWN -> listOf(2); Key.LEFT -> listOf(3)
        Key.DIGIT -> when (digit) { 2 -> listOf(0); 6 -> listOf(1); 8 -> listOf(2); 4 -> listOf(3); 1 -> listOf(0, 3); 3 -> listOf(0, 1); 7 -> listOf(2, 3); 9 -> listOf(2, 1); else -> emptyList() }
        else -> emptyList()
    }

    private fun shooterKey(key: Key, digit: Int): Action {
        val dirs = shotDirs(key, digit)
        if (dirs.isNotEmpty()) {
            if (shooter.state == Shooter.State.READY) shooter.toggle()
            dirs.forEach { shooter.hold(it, true) }
            return Action.Redraw
        }
        when {
            key == Key.OK || (key == Key.DIGIT && digit == 5) -> shooter.fireDown()
            key == Key.POUND || (key == Key.DIGIT && digit == 0) -> shooter.podToggle()
            key == Key.SOFT_LEFT || key == Key.STAR -> shooter.toggle()
            key == Key.SOFT_RIGHT -> { shooter.reset(); leave() }
            key == Key.END -> { shooter.reset(); goHome() }
            else -> return Action.None
        }
        return Action.Redraw
    }

    /** A key came up: the blaster stops moving that way, or lets a charged beam go. */
    /**
     * The delete key (top right) is being held: where a text can be edited, delete a word (a number goes whole). Returns false when this screen has nothing to delete
     * this way, so the caller stops repeating. A short tap still deletes one character, through [onKey].
     */
    fun onHoldDelete(): Boolean {
        when (screen) {
            Screen.WRITE -> when (writeField) {
                0 -> { if (writeTo.isEmpty()) return false; writeTo = ""; return true }
                1 -> {
                    if (seq.isNotEmpty()) commit()
                    if (writeText.isEmpty() || cursor == 0) return false
                    val (t, c) = WordDelete.back(writeText, cursor); writeText = t; cursor = c; lastDigit = -1; return true
                }
                else -> return false
            }
            Screen.DIAL -> { if (dialNumber.isEmpty()) return false; dialNumber = ""; return true }
            Screen.CALC -> return calc.clear()
            Screen.WAPAIR -> { if (waCode != null || waLinked || waPairNumber.isEmpty()) return false; waPairNumber = ""; return true }
            else -> return false
        }
    }

    fun onRelease(key: Key, digit: Int): Action {
        if (screen != Screen.SHOOTER) return Action.None
        val dirs = shotDirs(key, digit)
        if (dirs.isNotEmpty()) { dirs.forEach { shooter.hold(it, false) }; return Action.None }
        if (key == Key.OK || (key == Key.DIGIT && digit == 5)) shooter.fireUp()
        return Action.None
    }

    private fun seedsKey(key: Key, digit: Int): Action {
        when (key) {
            Key.LEFT -> seeds.moveCursor(-1); Key.RIGHT -> seeds.moveCursor(1)
            Key.DIGIT -> if (digit in 1..6) { seeds.select(digit - 1); if (!seeds.over) seeds.play() }
            Key.OK, Key.SOFT_LEFT -> if (seeds.over) seeds.reset() else seeds.play()
            Key.SOFT_RIGHT -> leave()
            Key.END -> goHome()
            else -> return Action.None
        }
        return Action.Redraw
    }

    /** One step of whatever game is on screen; the activity calls it on a timer while there is something to step. */
    fun gameTick(): Action {
        when (screen) {
            Screen.SNAKE -> { if (snake.state != Snake.State.RUNNING) return Action.None; snake.step(); if (snake.score > snakeBest) snakeBest = snake.score }
            Screen.PAIRS -> { if (!pairs.waiting) return Action.None; pairs.resolve() }
            Screen.SHOOTER -> { if (shooter.state != Shooter.State.RUNNING) return Action.None; shooter.tick(); if (shooter.score > shooterBest) shooterBest = shooter.score }
            Screen.SEEDS -> { if (!seeds.phoneToMove) return Action.None; seeds.phoneMove() }
            else -> return Action.None
        }
        return Action.Redraw
    }

    /** How long until the game on screen next needs a tick, or null when it is waiting for a key. */
    fun gameDelayMs(): Long? = when (screen) {
        Screen.SNAKE -> if (snake.state == Snake.State.RUNNING) snake.stepMs else null
        Screen.PAIRS -> if (pairs.waiting) 900L else null
        Screen.SHOOTER -> if (shooter.state == Shooter.State.RUNNING) shooter.tickMs else null
        Screen.SEEDS -> if (seeds.phoneToMove) 800L else null
        else -> null
    }

    /** The Extras screen: Weather, Classic Games, Calculator, Navigate, pinned apps and Android Apps, as far as the mode shows them (the ones a mode can hide come last). */
    var extrasMenu: List<MenuItem> = emptyList()

    private fun extrasKey(key: Key): Action = move(key, extrasMenu.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> open(extrasMenu.getOrNull(selected))
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    /** The options of the Phone screen (the left soft key on the dial pad): the Call log and Contacts, both opened as steps inside the dialler. */
    private fun phoneMenuKey(key: Key): Action = move(key, 3) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (selected) { 0 -> openCallLog(Screen.DIAL); 1 -> openContacts(Screen.DIAL); else -> openKeysHelp(Screen.DIAL) }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> Action.CallKey
        else -> Action.None
    }

    private fun appList(key: Key): Action = move(key, apps.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> apps.getOrNull(selected)?.let { Action.Launch(it.pkg) } ?: Action.None
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun menu(key: Key, digit: Int): Action = when (layout) {
        Layout.GRID -> menuGrid(key, digit)
        Layout.CROSS -> menuCross(key, digit)
        else -> menuList(key, digit)
    }

    /** Calm cards: whether this theme is showing. */
    val calm: Boolean get() = Themes.byId(theme).skin == "calm"
    /** The main menu and the menus behind it: calm cards draws all of these in the chosen menu style. */
    private val menuScreens get() = setOf(Screen.MENU, Screen.SETTINGS, Screen.LOOK, Screen.SOUNDSET, Screen.THISPHONE, Screen.CONNECTIONS, Screen.EXTRAS, Screen.MESSAGES, Screen.PHONEMENU, Screen.CLOCK, Screen.GAMES, Screen.MUSICMENU)
    /** Whether this screen is drawn in one of calm cards' menu styles, and not as a plain list. */
    val menuStyled: Boolean get() = calm && screen in menuScreens && style.calmMenu != "list" && menuEntries.isNotEmpty()
    private val crossMenu get() = calm && style.calmMenu == "cross"

    /** One place in a styled menu. */
    data class MenuEntry(val label: String, val icon: String)
    /** What a styled menu shows on this screen, in the order of [rows]. */
    val menuEntries: List<MenuEntry> get() = when {
        screen != Screen.MENU -> rows.map { MenuEntry(it, rowIcon(it)) }
        crossMenu -> crossLeaves.map { it.entry }
        else -> items.map { MenuEntry(it.label, iconFor(it)) }
    }

    /** The picture for a row of one of the menus behind the main menu, by what it says. */
    private fun rowIcon(row: String): String {
        if (screen == Screen.EXTRAS) extrasMenu.firstOrNull { it.label == row }?.let { return if (it.pkg == GALLERY_PKG) "gallery" else iconFor(it) }
        return ROW_ICONS.firstOrNull { row.startsWith(it.first) }?.second ?: when (screen) { Screen.GAMES -> "games"; else -> "app" }
    }

    private class Leaf(val heading: Int, val entry: MenuEntry, val open: () -> Action)

    /** Every place the cross menu offers: the main menu's entries, with those that are only menus replaced by what is in them. */
    private val crossLeaves: List<Leaf> get() {
        val out = ArrayList<Leaf>()
        fun add(heading: Int, label: String, icon: String, open: () -> Action) { if (out.none { it.heading == heading && it.entry.label == label }) out.add(Leaf(heading, MenuEntry(label, icon), open)) }
        val g = io.github.durkimat.phoneguard.calm.CrossGroups
        fun place(item: MenuItem) {
            val icon = iconFor(item)
            when {
                item.pkg == dialerApp -> { add(g.TALK, "Dial a number", "calls") { openPhoneMenu() }; add(g.TALK, "Call log", "calls") { openCallLog(Screen.MENU) } }
                item.pkg == messagesApp -> messageIds.forEachIndexed { n, id ->
                    val label = messagesRows[n]
                    add(g.TALK, label, ROW_ICONS.firstOrNull { label.startsWith(it.first) }?.second ?: "messages") { messageEntry(messageIds.indexOf(id)) }
                }
                item.pkg == contactsApp || item.pkg == CALLLOG_PKG || item.pkg == NOTES_PKG || item.pkg == MAIL_PKG -> add(g.TALK, item.label, icon) { open(item) }
                item.pkg == MUSIC_PKG -> musicMenuRows.filter { it == "Internet Radio" || it == "Spotify" || it == MY_MUSIC }.forEach { name -> add(g.MEDIA, name, if (name == "Internet Radio") "radio" else "music") { openProvider(name) } }
                item.pkg == CAMERA_PKG || item.pkg in CAMERA_APPS -> add(g.MEDIA, item.label, "camera") { open(item) }
                item.pkg == GALLERY_PKG -> add(g.MEDIA, item.label, "gallery") { open(item) }
                item.pkg == CLOCK_PKG -> clockRows.forEach { name -> add(g.DAY, name, if (name.startsWith("Set time")) "globe" else "alarm") { openClockEntry(name) } }
                item.pkg == CALENDAR_PKG || item.pkg == WEATHER_PKG -> add(g.DAY, item.label, icon) { open(item) }
                item.pkg == EXTRAS_PKG -> extrasMenu.forEach { place(it) }
                item.pkg == SETTINGS_PKG -> groupRows(Screen.SETTINGS).forEach { name -> add(g.PHONE, name, ROW_ICONS.firstOrNull { name.startsWith(it.first) }?.second ?: "settings") { openSetting(name) } }
                item.pkg == RUNNING_PKG -> add(g.PHONE, item.label, "apps") { open(item) }
                else -> add(g.EXTRAS, item.label, icon) { open(item) }
            }
        }
        items.forEach { place(it) }
        return out.sortedBy { it.heading } // stable: within a heading they keep the menus' own order
    }

    /** The cross menu's headings and which entries sit under each. */
    val crossGroups: List<io.github.durkimat.phoneguard.calm.CrossGroup> get() = io.github.durkimat.phoneguard.calm.CrossGroups.of(crossLeaves.map { it.heading })

    /** The cross menu: Left and Right change heading, Up and Down move within it (the list scrolls), numbers count within it. */
    private fun menuCross(key: Key, digit: Int): Action {
        val leaves = crossLeaves; val groups = io.github.durkimat.phoneguard.calm.CrossGroups.of(leaves.map { it.heading })
        if (leaves.isEmpty()) return menuList(key, digit)
        selected = selected.coerceIn(0, leaves.size - 1)
        val g = groups.indexOfFirst { selected in it.entries }.coerceAtLeast(0)
        val here = groups[g].entries
        return when (key) {
            Key.LEFT, Key.RIGHT -> { val to = (g + if (key == Key.LEFT) -1 else 1).coerceIn(0, groups.size - 1); if (to != g) selected = groups[to].entries.first(); Action.Redraw }
            Key.UP, Key.DOWN -> { selected = here[(here.indexOf(selected) + (if (key == Key.UP) -1 else 1) + here.size) % here.size]; Action.Redraw }
            Key.OK, Key.SOFT_LEFT -> leaves[selected].open()
            Key.DIGIT -> here.getOrNull((if (digit == 0) 10 else digit) - 1)?.let { selected = it; leaves[it].open() } ?: Action.None
            else -> menuList(key, digit)
        }
    }

    /** The grid: the D-pad moves in four directions; OK and the left key open the entry, the right key and End go home. */
    private fun menuGrid(key: Key, digit: Int): Action = when (key) {
        Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT -> { selected = gridNeighbour(selected, items.size, key); Action.Redraw }
        Key.OK, Key.SOFT_LEFT -> open(items.getOrNull(selected))
        Key.SOFT_RIGHT, Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> openCallLog(Screen.MENU)
        Key.DIGIT -> { val i = if (digit == 0) 9 else digit - 1; items.getOrNull(i)?.let { selected = i; open(it) } ?: Action.None }
        else -> Action.None
    }

    private fun menuList(key: Key, digit: Int): Action = when (key) {
        Key.UP -> if (items.isEmpty()) Action.None else { selected = (selected - 1 + items.size) % items.size; Action.Redraw }
        Key.DOWN -> if (items.isEmpty()) Action.None else { selected = (selected + 1) % items.size; Action.Redraw }
        Key.OK, Key.SOFT_LEFT -> open(items.getOrNull(selected))
        Key.SOFT_RIGHT, Key.END -> { goHome(); Action.Redraw }
        Key.CALL -> openCallLog(Screen.MENU)
        // 1 to 9 jump straight to that entry, like a Nokia menu
        Key.DIGIT -> { val i = if (digit == 0) 9 else digit - 1; items.getOrNull(i)?.let { selected = i; open(it) } ?: Action.None }
        else -> Action.None
    }

    // ---- Calendar
    var zone: java.time.ZoneId = java.time.ZoneId.systemDefault()
    /** The clock, so a test can say what time it is. */
    var nowMs: () -> Long = { System.currentTimeMillis() }
    val today: java.time.LocalDate get() = java.time.Instant.ofEpochMilli(nowMs()).atZone(zone).toLocalDate()
    /** The occurrences the activity loaded after a [Action.CalLoad], the window they cover, and the calendars an event may be added to. */
    var calEvents: List<CalEvent> = emptyList()
    var calRange: Pair<Long, Long> = 0L to 0L
    var calWritable: List<CalInfo> = emptyList()
    /** The day the agenda starts at (null: today) and the day highlighted in the month. */
    var calFrom: java.time.LocalDate? = null
    var calDay: java.time.LocalDate = java.time.LocalDate.now()
    private var shown: CalEvent? = null
    var form: Form? = null
        private set
    /** The page screens (an event, a mail) show a head line and a body, scrolled by [scroll]. */
    var pageHead = ""
        private set
    var pageBody = ""
        private set
    val agenda: List<AgendaItem> get() = Cal.agenda(calEvents, calFrom ?: today, 90, zone)
    val calShown: CalEvent? get() = shown

    private fun calLoad(center: java.time.LocalDate): Action {
        val from = Cal.dayStart(center.minusDays(60), zone); val to = Cal.dayStart(center.plusDays(240), zone)
        calRange = from to to
        return Action.CalLoad(from, to)
    }
    /** Asks for more events when [day] is near or outside the window already loaded. */
    private fun calNeeds(day: java.time.LocalDate): Action? {
        val t = Cal.dayStart(day, zone)
        return if (t < calRange.first + 14 * 86_400_000L || t > calRange.second - 14 * 86_400_000L) calLoad(day) else null
    }
    private fun openCalendar(): Action { calFrom = null; calDay = today; enter(Screen.CALENDAR); return calLoad(today) }

    private fun calendarKey(key: Key): Action {
        val items = agenda
        return move(key, maxOf(1, items.size)) ?: when (key) {
            Key.OK -> items.getOrNull(selected)?.let { showEvent(it.event) } ?: Action.None
            Key.SOFT_LEFT -> { enter(Screen.CALMENU); Action.Redraw }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun showEvent(e: CalEvent): Action {
        shown = e; scroll = 0
        pageHead = Cal.when_(e, zone)
        pageBody = listOf(e.title.ifBlank { "(no title)" }, if (e.place.isBlank()) "" else "At " + e.place,
            if (e.repeat.isBlank()) "" else Cal.repeatName(e.repeat), e.notes).filter { it.isNotBlank() }.joinToString("\n\n")
        enter(Screen.EVENT)
        return Action.Redraw
    }

    private fun calMenuKey(key: Key): Action = move(key, 4) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when (selected) {
            0 -> { openForm(eventForm(Cal.newEvent(calFrom ?: today, nowMs(), zone, calWritable.firstOrNull()?.id ?: 0))); Action.Redraw }
            1 -> { goTo(Screen.CALMONTH); calDay = calFrom ?: today; calNeeds(calDay) ?: Action.Redraw }
            2 -> { calFrom = null; leave(); selected = 0; Action.Redraw }
            else -> openKeysHelp(Screen.CALMONTH)
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun calMonthKey(key: Key, digit: Int): Action {
        fun go(d: java.time.LocalDate): Action { calDay = d; return calNeeds(d) ?: Action.Redraw }
        return when (key) {
            Key.UP -> go(calDay.minusDays(7))
            Key.DOWN -> go(calDay.plusDays(7))
            Key.LEFT -> go(calDay.minusDays(1))
            Key.RIGHT -> go(calDay.plusDays(1))
            Key.STAR -> go(calDay.minusMonths(1))
            Key.POUND -> go(calDay.plusMonths(1))
            Key.DIGIT -> if (digit == 0) go(today) else Action.None
            Key.OK, Key.SOFT_LEFT -> { leaveTo(Screen.CALENDAR, 0); calFrom = calDay; Action.Redraw } // chosen: the calendar from that day
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private fun eventKey(key: Key): Action {
        val lines = wrapper(pageBody).size
        return when (key) {
            Key.DOWN -> if (scroll + pageLines < lines) { scroll += pageLines; Action.Redraw } else Action.None
            Key.UP -> if (scroll > 0) { scroll = (scroll - pageLines).coerceAtLeast(0); Action.Redraw } else Action.None
            Key.OK, Key.SOFT_LEFT -> { enter(Screen.EVMENU); Action.Redraw }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private val evMenuRows: List<String> get() = when {
        shown?.writable != true -> listOf("Read only calendar")
        else -> listOf("Edit", "Delete")
    }

    private fun evMenuKey(key: Key): Action = move(key, evMenuRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> {
            val e = shown
            when {
                e == null || !e.writable -> Action.None
                selected == 0 -> { openForm(eventForm(if (e.repeat.isNotBlank() && e.seriesStart > 0) e.copy(start = e.seriesStart, end = e.seriesEnd) else e)); Action.Redraw }
                else -> ask("Delete event?", e.title + if (e.repeat.isNotBlank()) ". All its repeats go too." else "", "No, keep it", "Yes, delete it") { leaveTo(Screen.CALENDAR, 0); notice = "Deleted"; Action.CalDelete(e.id) }
            }
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** Opens a form on top of the screen (or option menu) it was chosen from. */
    private fun openForm(f: Form) { form = f; goTo(Screen.FORM) }

    private fun formKey(key: Key): Action {
        val f = form ?: run { goHome(); return Action.Redraw }
        val rs = f.rowsOf()
        selected = selected.coerceIn(0, (rs.size - 1).coerceAtLeast(0))
        val r = rs.getOrNull(selected)
        fun step(dir: Int, big: Boolean): Action { val s = r?.onStep ?: return Action.None; s(dir, big); return Action.Redraw }
        return move(key, rs.size) ?: when (key) {
            Key.OK -> when {
                r == null -> Action.None
                r.onText != null -> startText(r.label, r.initial(), Screen.FORM, r.exact, r.numeric, r.person) { t -> r.onText.invoke(t); Action.Redraw }
                r.run != null -> r.run.invoke()
                r.onStep != null && r.okStep -> step(1, false)
                else -> Action.None
            }
            Key.LEFT -> step(-1, false)
            Key.RIGHT -> step(1, false)
            Key.STAR -> step(-1, true)
            Key.POUND -> step(1, true)
            Key.SOFT_LEFT -> f.onPrimary()
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    /** The edit form for an event (a new one has id 0): title, when, repeat, reminder, place, notes. Save is the left soft key. */
    private fun eventForm(e0: CalEvent): Form {
        var e = e0
        fun day(d: java.time.LocalDate) = Cal.dayName(d) + " " + d.dayOfMonth + " " + Cal.monthName(d.monthValue).take(3)
        fun brief(s: String) = if (s.isBlank()) "None" else s.lineSequence().first().take(18)
        val rows: () -> List<FormRow> = {
            buildList {
                add(FormRow("Title", { brief(e.title).let { if (e.title.isBlank()) "-" else it } }, { e = e.copy(title = it) }, { e.title }))
                add(FormRow("Date", { day(Cal.startDate(e, zone)) }, onStep = { d, big -> e = Cal.shiftDays(e, (if (big) 7L else 1L) * d, zone) }))
                if (e.allDay) add(FormRow("Last day", { day(Cal.endDate(e, zone)) }, onStep = { d, big -> e = Cal.shiftLastDay(e, (if (big) 7L else 1L) * d) }))
                else {
                    add(FormRow("Starts", { Cal.clock(e.start, zone) }, onStep = { d, big -> e = Cal.shiftTime(e, (if (big) 60L else 15L) * d) }))
                    add(FormRow("Ends", { Cal.clock(e.end, zone) }, onStep = { d, big -> e = Cal.shiftEnd(e, (if (big) 60L else 15L) * d) }))
                }
                add(FormRow("All day", { if (e.allDay) "Yes" else "No" }, onStep = { _, _ -> e = if (e.allDay) Cal.toTimed(e, zone) else Cal.toAllDay(e, zone) }, okStep = true))
                add(FormRow("Repeat", { Cal.repeatName(e.repeat) }, onStep = { d, _ -> e = e.copy(repeat = Cal.stepRepeat(e.repeat, d)) }))
                add(FormRow("Reminder", { Cal.reminderName(e.reminder) }, onStep = { d, _ -> e = e.copy(reminder = Cal.stepReminder(e.reminder, d)) }))
                add(FormRow("Place", { brief(e.place) }, { e = e.copy(place = it) }, { e.place }))
                add(FormRow("Notes", { brief(e.notes) }, { e = e.copy(notes = it) }, { e.notes }))
                if (e.id == 0L && calWritable.size > 1) add(FormRow("Calendar", { calWritable.firstOrNull { it.id == e.calId }?.name ?: calWritable.first().name },
                    onStep = { d, _ -> val i = calWritable.indexOfFirst { it.id == e.calId }.coerceAtLeast(0); e = e.copy(calId = calWritable[(i + d + calWritable.size) % calWritable.size].id) }))
            }
        }
        return Form(if (e0.id == 0L) "New event" else "Edit event", "Save", rows) {
            if (e.title.isBlank()) { notice = "Enter a title"; Action.Redraw }
            else { val out = e; leaveTo(Screen.CALENDAR, 0); notice = "Saved"; Action.CalSave(out) }
        }
    }

    /** Types some text on the write screen, filled with [initial], and runs [done] with it when the owner presses Done. */
    fun startText(head: String, initial: String, back: Screen, exact: Boolean = false, numeric: Boolean = false, person: Boolean = false, done: (String) -> Action): Action {
        startWrite("-", back)
        writeHead = head; writeDone = done; writeExact = exact; writeNumeric = numeric; writePerson = person
        writeText = initial; cursor = initial.length
        return Action.Redraw
    }
    var writeHead: String? = null
        private set
    private var writeDone: ((String) -> Action)? = null
    private var writeExact = false
    private var writeNumeric = false
    private var writePerson = false
    private val exactTyping: Boolean get() = writeWifi != null || writeExact

    // ---- Mail
    /** The address of the account that is set up, or null; the headers kept on the phone; and a short line about the last check. */
    var mailConfig: MailAccount? = null
    val mailAccount: String? get() = mailConfig?.address
    var mailInbox: List<MailHeader> = emptyList()
    var mailSent: List<MailHeader> = emptyList()
    var mailStatus = ""
    private var mailSentBox = false
    private var mailOpen: MailHeader? = null
    private val mailList: List<MailHeader> get() = if (mailSentBox) mailSent else mailInbox
    private val mailUnread: Int get() = mailInbox.count { it.unread }

    private fun openMail(): Action { enter(Screen.MAILBOX); return Action.MailSync(false) }

    private val mailBoxRows: List<String> get() =
        if (mailAccount == null) listOf("Set up email")
        else listOf("Inbox" + (if (mailUnread > 0) " ($mailUnread)" else ""), "Sent", "Write message", "Check mail now" + (if (mailStatus.isNotBlank()) " - $mailStatus" else ""), "Account")

    private fun mailBoxKey(key: Key): Action = move(key, mailBoxRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when {
            mailAccount == null -> { pushForm(accountForm()); Action.Redraw }
            selected == 0 || selected == 1 -> { mailSentBox = selected == 1; enter(Screen.MAILLIST); Action.Redraw }
            selected == 2 -> { pushForm(composeForm("", "", "")); Action.Redraw }
            selected == 3 -> { mailStatus = "Checking..."; Action.MailSync(true) }
            else -> { pushForm(accountForm()); Action.Redraw }
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun mailListKey(key: Key): Action = move(key, maxOf(1, mailList.size)) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> mailList.getOrNull(selected)?.let { openMessage(it) } ?: Action.None
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun mailWhen(ms: Long): String {
        val t = java.time.Instant.ofEpochMilli(ms).atZone(zone)
        return if (t.toLocalDate() == today) Cal.clock(ms, zone) else t.dayOfMonth.toString() + " " + Cal.monthName(t.monthValue).take(3) + " " + Cal.clock(ms, zone)
    }

    private fun openMessage(h: MailHeader): Action {
        mailOpen = h; scroll = 0
        pageHead = (if (mailSentBox) "To " + h.to.ifBlank { h.from } else h.from) + "  " + mailWhen(h.date)
        pageBody = h.subject + "\n\nLoading..."
        enter(Screen.MAILMSG)
        if (h.unread && !mailSentBox) mailInbox = mailInbox.map { if (it.uid == h.uid) it.copy(unread = false) else it }
        return Action.MailFetch(mailSentBox, h.uid)
    }

    /** The text of the open message arrived (or could not be fetched). */
    fun setMailBody(uid: Long, text: String) {
        val h = mailOpen ?: return
        if (h.uid == uid && screen in setOf(Screen.MAILMSG, Screen.MAILMENU)) pageBody = h.subject + "\n\n" + text
    }

    private fun mailMsgKey(key: Key): Action {
        val lines = wrapper(pageBody).size
        return when (key) {
            Key.DOWN -> if (scroll + pageLines < lines) { scroll += pageLines; Action.Redraw } else Action.None
            Key.UP -> if (scroll > 0) { scroll = (scroll - pageLines).coerceAtLeast(0); Action.Redraw } else Action.None
            Key.OK, Key.SOFT_LEFT -> { enter(Screen.MAILMENU); Action.Redraw }
            Key.SOFT_RIGHT -> { leave(); Action.Redraw }
            Key.END -> { goHome(); Action.Redraw }
            else -> Action.None
        }
    }

    private val mailMenuRows: List<String> get() = when {
        mailSentBox -> listOf("Delete")
        else -> listOf("Reply", "Delete", "Mark unread")
    }

    private fun mailMenuKey(key: Key): Action = move(key, mailMenuRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> {
            val h = mailOpen
            val row = mailMenuRows[selected.coerceIn(0, mailMenuRows.size - 1)]
            when {
                h == null -> Action.None
                row == "Reply" -> { openForm(composeForm(h.addr, if (h.subject.startsWith("Re:", true)) h.subject else "Re: " + h.subject, "")); Action.Redraw }
                row == "Delete" -> ask("Delete email?", h.subject, "No, keep it", "Yes, delete it") {
                    leaveTo(Screen.MAILLIST, 0); val sent = mailSentBox; if (sent) mailSent = mailSent.filter { it.uid != h.uid } else mailInbox = mailInbox.filter { it.uid != h.uid }; notice = "Deleted"; Action.MailDelete(sent, h.uid)
                }
                else -> { // Mark unread
                    leaveTo(Screen.MAILLIST, 0); mailInbox = mailInbox.map { if (it.uid == h.uid) it.copy(unread = true) else it }; notice = "Marked unread"; Action.MailSeen(h.uid, false)
                }
            }
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    /** Pushes a form on top of this screen (Back returns here), unlike [openForm], which takes this screen's place. */
    private fun pushForm(f: Form) { form = f; enter(Screen.FORM) }

    private fun composeForm(to0: String, subject0: String, body0: String): Form {
        var to = to0; var subject = subject0; var body = body0
        val rows: () -> List<FormRow> = { listOf(
            FormRow("To", { to.ifBlank { "-" } }, { to = it.trim() }, { to }, exact = true),
            FormRow("Subject", { subject.ifBlank { "-" } }, { subject = it }, { subject }),
            FormRow("Message", { body.lineSequence().firstOrNull().orEmpty().take(18).ifBlank { "-" } }, { body = it }, { body }),
        ) }
        return Form("Write message", "Send", rows) {
            val rcpt = to.split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            when {
                rcpt.isEmpty() || rcpt.any { !it.contains('@') } -> { notice = "Check the To address"; Action.Redraw }
                body.isBlank() -> { notice = "Write a message first"; Action.Redraw }
                else -> {
                    leaveTo(if (trail.any { it.screen == Screen.MAILLIST }) Screen.MAILLIST else Screen.MAILBOX, 0); notice = "Sending..."
                    Action.MailSend(rcpt, subject.ifBlank { "(no subject)" }, body)
                }
            }
        }
    }

    // ---- Screen lock
    /** Set by the activity: a secure lock exists; the phone can check its PIN; parent control is ready (Family, token active); the line about who set it; a note to show once. */
    var lockSet = false
    var lockKnown = false
    var lockParentReady = false
    var lockBy = ""

    private fun openLock(): Action {
        if (edition != "family") return Action.OpenAndroidLock // an Open phone has no parent control: Android's own screen does it
        pushForm(lockForm())
        return Action.LockLoad
    }

    /** The PIN could not be saved or removed: come back to the Screen lock page and say why, instead of dropping the person into Settings. */
    fun lockFailed(why: String) { if (screen == Screen.THISPHONE) { pushForm(lockForm()) }; notice = why }

    private fun lockForm(): Form {
        var cur = ""; var pin = ""; var again = ""
        val stars: (String) -> String = { if (it.isEmpty()) "-" else "*".repeat(it.length.coerceAtMost(8)) }
        val rows: () -> List<FormRow> = { buildList {
            add(FormRow("PIN", { if (!lockSet) "not set, 4 to 8 digits" else if (lockBy == "parent") "set by your parent" else "set" }))
            if (lockSet && !lockParentReady) add(FormRow("Allow parent help", run = { Action.ConfirmLockForParent }))
            if (lockSet && lockKnown) add(FormRow("Current PIN", { stars(cur) }, { cur = it.filter { ch -> ch.isDigit() }.take(8) }, { cur }, exact = true))
            add(FormRow("New PIN", { stars(pin) }, { pin = it.filter { ch -> ch.isDigit() }.take(8) }, { pin }, exact = true))
            add(FormRow("Repeat PIN", { stars(again) }, { again = it.filter { ch -> ch.isDigit() }.take(8) }, { again }, exact = true))
            if (lockSet) add(FormRow("Remove PIN", run = {
                if (lockKnown && cur.isEmpty()) { notice = "Enter the current PIN"; Action.Redraw }
                else ask("Remove PIN?", "The phone will then open without a PIN.", "No, keep it", "Yes, remove it") { leave(); notice = "Removing the PIN..."; Action.RemoveLockPin(cur) }
            }))
        } }
        return Form("Screen lock", "Save", rows) {
            when {
                pin.isEmpty() && again.isEmpty() -> { leave(); Action.Redraw }
                pin.length !in 4..8 -> { notice = "Use 4 to 8 digits"; Action.Redraw }
                pin != again -> { notice = "The two PINs differ"; Action.Redraw }
                lockSet && lockKnown && cur.isEmpty() -> { notice = "Enter the current PIN"; Action.Redraw }
                else -> { leave(); notice = "Saving the PIN..."; Action.SetLockPin(cur, pin) }
            }
        }
    }

    // ---- Mobile data plan
    /** The SIM's data for the home widget and the Data page; the plan being edited, the SIMs, and the renewal date text. Set by the activity. */
    var dataView: io.github.durkimat.phoneguard.core.DataView? = null
    var dataPlan = io.github.durkimat.phoneguard.core.DataPlan()
    var dataSims: List<Pair<Int, String>> = emptyList()
    var dataRenews = ""
    /** The allowance and renewal day are Android's own (its data warning or limit), as none is saved on the phone. */
    var dataFromAndroid = false
    /** The phone has no SIM it can read: the top bar says so where the signal bars would be. */
    var noSim = false
    /** The by-app page: the rows (or [dataAppsStatus] while loading or when nothing was used). Set by the activity. */
    var dataApps: List<String> = emptyList()
        private set
    var dataAppsStatus = ""
    fun setDataApps(rows: List<String>) { dataApps = rows; dataAppsStatus = if (rows.isEmpty()) "No mobile data used yet" else ""; selected = 0 }

    private val dataToggleRow: List<String> get() = if (dataShown) listOf("Mobile data: " + (if (connData == 2) "Off" else "On")) else emptyList()

    private val dataRows: List<String> get() {
        val v = dataView ?: return dataToggleRow + listOf(if (dataPlan.set) "No reading yet" else "No data plan set", if (dataPlan.set) "Change plan" else "Set up plan")
        return dataToggleRow + listOf("Used: " + io.github.durkimat.phoneguard.core.DataView.amount(v.used) + " (" + (v.fraction * 100).toInt() + "%)", "Left: " + io.github.durkimat.phoneguard.core.DataView.amount(v.left),
            "Allowance: " + io.github.durkimat.phoneguard.core.DataView.amount(v.allowance), "Renews: " + dataRenews.ifEmpty { "-" }) +
            listOf(if (dataFromAndroid) "Set by: Android" else "Set by: this phone") + (if (dataPlan.correctionMb != 0L) listOf("Correction: " + (if (dataPlan.correctionMb > 0) "+" else "") + dataPlan.correctionMb + " MB") else emptyList()) +
            listOf("By app", "Change plan")
    }

    private fun dataKey(key: Key): Action = move(key, dataRows.size) ?: when (key) {
        Key.OK, Key.SOFT_LEFT -> when {
            dataShown && selected == 0 -> Action.DataToggle
            selected == dataRows.size - 1 -> { pushForm(dataForm()); Action.Redraw }
            dataView != null && selected == dataRows.size - 2 -> { dataApps = emptyList(); dataAppsStatus = "Loading..."; enter(Screen.DATAAPPS); Action.DataByApp }
            else -> Action.None
        }
        Key.SOFT_RIGHT -> { leave(); Action.Redraw }
        Key.END -> { goHome(); Action.Redraw }
        else -> Action.None
    }

    private fun dataForm(): Form {
        val p0 = dataPlan
        var gb = if (p0.set) io.github.durkimat.phoneguard.core.DataPlan.gbText(p0.allowance) else ""
        var day = p0.renewDay; var start = p0.start; var warn = p0.warnPct; var corr = p0.correctionMb.toString(); var sim = p0.subId
        val rows: () -> List<FormRow> = { buildList {
            add(FormRow("Allowance GB", { gb.ifBlank { "-" } }, { gb = it.trim().replace(',', '.') }, { gb }, exact = true))
            add(FormRow("Renews on day", { if (start.isNotBlank()) "(date set)" else day.toString() }, onStep = { d, big -> day = (day + d * (if (big) 5 else 1) - 1).mod(28) + 1; start = "" }))
            add(FormRow("Or start date", { start.ifBlank { "-" } }, { start = it.trim() }, { start }, exact = true))
            add(FormRow("Warn at %", { warn.toString() }, onStep = { d, big -> warn = (warn + d * (if (big) 10 else 1)).coerceIn(1, 50) }))
            add(FormRow("Correction MB", { corr }, { corr = it.trim() }, { corr }, exact = true))
            if (dataSims.size > 1) add(FormRow("SIM", { dataSims.firstOrNull { it.first == sim }?.second ?: "Data SIM" }, onStep = { d, _ ->
                val ids = listOf(-1) + dataSims.map { it.first }; sim = ids[(ids.indexOf(sim).coerceAtLeast(0) + d).mod(ids.size)] }))
        } }
        return Form("Mobile data plan", "Save", rows) {
            val bytes = gb.toDoubleOrNull()?.let { (it * 1e9).toLong() } ?: 0L
            when {
                gb.isNotBlank() && bytes <= 0 -> { notice = "Allowance in GB, like 10 or 7.5"; Action.Redraw }
                start.isNotBlank() && io.github.durkimat.phoneguard.core.DataPlan.parseDate(start) == null -> { notice = "Date like 2026-12-12"; Action.Redraw }
                corr.isNotBlank() && corr.toLongOrNull() == null -> { notice = "Correction is a whole number of MB"; Action.Redraw }
                else -> { leave(); notice = "Saved"; Action.SaveDataPlan(io.github.durkimat.phoneguard.core.DataPlan(bytes, day, start, warn, corr.toLongOrNull() ?: 0L, sim)) }
            }
        }
    }

    private fun accountForm(): Form {
        var address = mailAccount ?: ""; var password = ""; var name = ""; var imap = ""; var smtp = ""
        val known: () -> Boolean = { MailPresets.forAddress(address) != null || address.endsWith(Mail_DEMO) }
        val rows: () -> List<FormRow> = { buildList {
            if (mailAccount == null) add(FormRow("Address", { address.ifBlank { "-" } }, { address = it.trim() }, { address }, exact = true))
            else add(FormRow("Account", { address }))
            add(FormRow("Password", { if (password.isEmpty()) "-" else "*".repeat(password.length.coerceAtMost(16)) }, { password = it }, { password }, exact = true))
            if (mailAccount == null && address.contains('@') && !known()) {
                add(FormRow("IMAP server", { imap.ifBlank { MailPresets.guess(address)?.imapHost ?: "-" } }, { imap = it.trim() }, { imap.ifBlank { MailPresets.guess(address)?.imapHost ?: "" } }, exact = true))
                add(FormRow("SMTP server", { smtp.ifBlank { MailPresets.guess(address)?.smtpHost ?: "-" } }, { smtp = it.trim() }, { smtp.ifBlank { MailPresets.guess(address)?.smtpHost ?: "" } }, exact = true))
            }
            if (mailAccount == null) add(FormRow("Your name", { name.ifBlank { "-" } }, { name = it }, { name }))
            if (mailAccount != null) add(FormRow("Remove account", run = {
                ask("Remove account?", "Email comes off this phone. The account itself is not changed.", "No, keep it", "Yes, remove it") { leaveTo(Screen.MAILBOX, 0); notice = "Account removed"; Action.MailRemove }
            }))
        } }
        return Form(if (mailAccount == null) "Set up email" else "Account", "Save", rows) {
            val a = address.trim()
            val base = mailConfig?.takeIf { it.address == a } ?: MailPresets.forAddress(a) ?: if (a.endsWith(Mail_DEMO)) MailAccount(a, imapHost = "demo", smtpHost = "demo") else MailPresets.guess(a)
            when {
                mailAccount != null && password.isEmpty() -> { leaveTo(Screen.MAILBOX, 0); Action.Redraw }
                base == null -> { notice = "Enter your email address"; Action.Redraw }
                password.isEmpty() && !a.endsWith(Mail_DEMO) -> { notice = "Enter the password"; Action.Redraw }
                else -> {
                    val acct = base.copy(name = name.trim(), imapHost = imap.ifBlank { base.imapHost }, smtpHost = smtp.ifBlank { base.smtpHost })
                    leaveTo(Screen.MAILBOX, 0); mailStatus = "Signing in..."
                    Action.MailSetup(acct, password)
                }
            }
        }
    }
    private val Mail_DEMO = "@demo.local"
}

enum class BadgeKind { SMS, WHATSAPP, MISSED, NOTES, MUSIC, MAIL }
data class Badge(val kind: BadgeKind, val count: Int)

/** The battery page: level, charging, a rough time left, today's screen time and the apps that used it most. */
data class BatteryInfo(val level: Int, val charging: Boolean, val hoursLeft: Double?, val screenMinutes: Int, val top: List<Pair<String, Int>>)

/** What the home screen shows besides the menu. Plain data so a skin can draw it any way it likes. */
data class HomeInfo(
    val time: String,
    val date: String,
    val modeLine: String,
    /** What wants attention, drawn as small symbols with a count: new texts, new WhatsApp messages, missed calls. */
    val badges: List<Badge>,
    val batteryPct: Int,
    val charging: Boolean,
    /** -1 means no SIM, otherwise 0 to 4 bars. */
    val signalBars: Int,
    val softLeft: String,
    val softRight: String,
    /** The next two timed events, one line each ("15:00 Dentist", "20/11 09:00 Football"), or fewer; empty when there are none. */
    val nextEvents: List<NextEvent> = emptyList(),
    /** Wi-Fi: -1 not shown (the mode hides it), 0 not connected (drawn greyed), 1 connected. */
    val wifi: Int = -1,
    /** Bluetooth: -1 not shown, 0 on but nothing connected (drawn faint), 1 a device is connected, 2 switched off (faint with a slash). */
    val bt: Int = -1,
    /** Mobile data: -1 not shown (no SIM, or the mode hides it), 0 on but not in use, 1 in use, 2 switched off. Wi-Fi above takes 2 for switched off too. */
    val data: Int = -1,
    /** The SIM's mobile data (null when there is no plan, no SIM, or the mode hides it). */
    val dataView: io.github.durkimat.phoneguard.core.DataView? = null,
    /** The mode in force wants a plain wallpaper. */
    val plainWall: Boolean = false,
    /** What is playing (or paused), for the home screen's one-line Now playing; null when nothing is, or the mode has no music. */
    val nowPlaying: io.github.durkimat.phoneguard.music.MusicInfo? = null,
    /** An alarm is switched on: a small bell shows in the top bar. */
    val alarmSet: Boolean = false,
    /** When the running timer ends (epoch ms), 0 when none runs: a timer mark in the top bar and the time left under the clock. */
    val timerEndAt: Long = 0L,
    /** The next alarm's time ("07:00") for the home screen, under the clock; empty when no alarm is on. */
    val alarmText: String = "",
    /** Music is playing (the right key goes straight to Now playing). It is not a count on the home screen any more: zone 5 shows it. */
    val musicOn: Boolean = false,
)

/** One event of the Now strip: the time (and date) that stays still, and the title that may scroll. */
data class NextEvent(val prefix: String, val title: String)

/** A way of drawing the launcher. The engine never knows which one is in use. */
interface LauncherSkin {
    val id: String
    fun create(context: android.content.Context): android.view.View
    fun render(model: LauncherModel, info: HomeInfo)
}
