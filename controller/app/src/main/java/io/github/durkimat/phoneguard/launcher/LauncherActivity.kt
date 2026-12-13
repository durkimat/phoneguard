package io.github.durkimat.phoneguard.launcher

import io.github.durkimat.phoneguard.Store
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import io.github.durkimat.phoneguard.Log
import io.github.durkimat.phoneguard.VOICE_ASSIST
import io.github.durkimat.phoneguard.WEB_SEARCH
import io.github.durkimat.phoneguard.whatsapp.WhatsApp

/**
 * A keypad-driven Home screen. It owns no behaviour of its own: [LauncherModel] decides what a key
 * does and a [LauncherSkin] draws the result. Touch is ignored.
 */
class LauncherActivity : Activity() {
    companion object {
        private const val DELETE_SONG = 41
        /** There is a new notice about an update: show it now if the launcher is in front (otherwise when it next is). */
        fun showAnnouncement() { current?.let { l -> l.runOnUiThread { l.showAnnouncementNow() } } }

        /** A message from the parent's phone is waiting: show it now if the launcher is in front (otherwise when it next is). */
        fun showMessages() { current?.let { l -> l.runOnUiThread { l.showMessagesNow() } } }

        /** A request for the idle screen, as the Home and hang-up keys send it: our own screens use it for their End key. */
        fun homeIntent(c: Context): Intent = Intent(c, LauncherActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        @Volatile private var words: WordList? = null
        const val EXTRA_DIAL = "dial"
        /** A spoken command (the Worker's checked JSON) for the launcher to act on, see [io.github.durkimat.phoneguard.voice.VoiceCommands]. */
        const val EXTRA_VOICE = "voice_cmd"
        /** Set while the Music screen is in front and the music plays on another Spotify device: the volume keys then change that device (returns its new level and short name). */
        @Volatile var remoteVolume: ((Boolean) -> Pair<Int, String>?)? = null
        @Volatile var remoteVolumePeek: (() -> Pair<Int, String>?)? = null
        @Volatile var inFront = false
        @Volatile private var current: LauncherActivity? = null
        /** True when one of our own text-entry screens is showing, so a spoken dictation goes there (our screens are drawn by hand and have no accessibility text field). */
        fun dictationTargetOpen(): Boolean { val a = current ?: return false; return inFront && a.model.screen == Screen.WRITE && a.model.writeWifi == null }
        /** Put dictated words into our own text-entry screen; false when none is open. */
        fun dictate(text: String): Boolean { val a = current ?: return false; if (!dictationTargetOpen()) return false; a.ui.post { a.model.voiceInsert(text); a.invalidate(D.SCREEN); a.refresh() }; return true }
    }

    private fun newSkin(kind: String): PaintedSkin = when (kind) {
        "mac" -> MacSkin()
        "calm" -> CalmSkin { m -> io.github.durkimat.phoneguard.calm.CalmState.want(this, m.wallId, m.style.calmAccent) { applyBarColour(); redraw() } }.also { s -> s.onBroken = { e -> calmFailed(e) } }
        else -> NokiaSkin()
    }.also { s -> s.onTap = { x, y -> perform(model.tap(x, y)) } }

    // ---- calm cards' way back to Nokia (see CalmGuard)

    private fun calmGuard(): io.github.durkimat.phoneguard.calm.CalmGuard {
        val p = prefs()
        return io.github.durkimat.phoneguard.calm.CalmGuard(p.getString("calm_guard_version", "") ?: "", p.getInt("calm_guard_strikes", 0)).forVersion(io.github.durkimat.phoneguard.BuildConfig.VERSION_NAME)
    }

    @android.annotation.SuppressLint("ApplySharedPref") // written before anything that could take the process down
    private fun keepGuard(g: io.github.durkimat.phoneguard.calm.CalmGuard) { prefs().edit().putString("calm_guard_version", g.version).putInt("calm_guard_strikes", g.strikes).commit() }

    private var calmStarted = false
    private val calmHealthy = Runnable { if (skinKind == "calm") keepGuard(calmGuard().healthy()) }

    /** Has this app crashed or stopped responding since [t]? A restart of the phone, an update or being closed is neither. */
    private fun crashedSince(t: Long): Boolean {
        return try {
            getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(packageName, 0, 32).any {
                it.timestamp >= t && it.processName == packageName && it.reason in intArrayOf(android.app.ApplicationExitInfo.REASON_CRASH,
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE, android.app.ApplicationExitInfo.REASON_ANR, android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
            }
        } catch (_: Exception) { true }
    }

    /** The theme to show for a chosen one: calm cards stands down to Nokia if it has been going wrong. The choice itself is kept. */
    private fun usable(theme: String): String {
        if (Themes.byId(theme).skin != "calm") return theme
        var g = calmGuard()
        if (!calmStarted && !g.blocked) {
            calmStarted = true
            g = g.sinceLast(crashedSince(prefs().getLong("calm_guard_started", 0L))).started()
            prefs().edit().putLong("calm_guard_started", System.currentTimeMillis()).apply()
            keepGuard(g)
            if (!g.blocked) ui.postDelayed(calmHealthy, io.github.durkimat.phoneguard.calm.CalmGuard.HEALTHY_AFTER_MS)
        }
        return if (g.blocked) Themes.DEFAULT else theme
    }

    private fun calmFailed(e: Throwable) {
        if (skinKind != "calm") return
        Log.log(this, "calm: stood down after ${e.javaClass.simpleName} at ${e.stackTrace.firstOrNull()}")
        ui.removeCallbacks(calmHealthy)
        keepGuard(calmGuard().failed()); applyLook(); model.notify("Calm cards had a problem, so Nokia is showing"); refresh()
    }
    private var skinKind = "nokia"
    private var skin: PaintedSkin = newSkin(skinKind)
    private var contentSet = false
    /** The look settings a parent is holding from HA; the phone's own choice for these is kept but not shown. */
    private var lockedLook: Set<String> = emptySet()
    private val model = LauncherModel().also { m -> m.emojiSource = { io.github.durkimat.phoneguard.picker.PickerActivity.emojiGroups(this) }; m.whereRecentsLoader = { io.github.durkimat.phoneguard.where.RecentPlaces.load(this) }; m.animationsOn = { try { android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f } catch (_: Exception) { true } } }
    private val ui = Handler(Looper.getMainLooper())
    private val calendar by lazy { io.github.durkimat.phoneguard.calendar.CompositeCalendar(this) }
    private val tick = object : Runnable { override fun run() { invalidate(D.INFO or (if (model.screen == Screen.RUNNING || model.screen == Screen.BATTERY) D.SCREEN else 0)); ui.postDelayed(this, 60_000) } }

    private val changes = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { invalidate(D.INFO or (if (i.action == Intent.ACTION_TIME_TICK || i.action?.startsWith("android.intent.action.PACKAGE") == true) D.APPS else 0)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        io.github.durkimat.phoneguard.calm.CalmState.onFailed = { e -> calmFailed(e) }
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        // if a swipe from the top does reveal the system bar, let it wear the theme's colours instead of a dark strip
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        applyLook()
        WhatsApp.onChange(waChanged)
        io.github.durkimat.phoneguard.music.Radio.onChange(radioChanged)
        io.github.durkimat.phoneguard.music.LocalMusic.onChange(radioChanged)
        try {
            contentResolver.registerContentObserver(android.provider.Telephony.Sms.CONTENT_URI, true, sms)
            contentResolver.registerContentObserver(android.provider.Telephony.MmsSms.CONTENT_URI, true, sms)
            contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, callLog)
            contentResolver.registerContentObserver(android.provider.ContactsContract.Contacts.CONTENT_URI, true, contactsObs)
            contentResolver.registerContentObserver(android.provider.CalendarContract.CONTENT_URI, true, calObs)
        } catch (e: Exception) { Log.log(this, "launcher observers: ${e.javaClass.simpleName}") }
        io.github.durkimat.phoneguard.keys.Torch.onChange(torchChanged)
        io.github.durkimat.phoneguard.LocationMark.onChange(torchChanged) // another top bar symbol: the same redraw
        io.github.durkimat.phoneguard.notes.Notes.onChange(notesChanged)
        model.predictiveOn = prefs().getBoolean("predictive", true)
        model.speakerShown = prefs().getBoolean("speaker", true)
        model.waNameStyle = prefs().getString("wa_names", NameStyle.DEFAULT) ?: NameStyle.DEFAULT
        model.snakeBest = prefs().getInt("snake_best", 0)
        model.shooterBest = prefs().getInt("shooter_best", 0)
        model.pairsBest = prefs().getInt("pairs_best", 0)
        Thread { LockWallpaper.apply(this, model.theme) }.start()
        loadWords()
        setContentView(skin.create(this)); contentSet = true
        refresh()
        pendingDial = intent?.getStringExtra(EXTRA_DIAL)
        pendingVoice = intent?.getStringExtra(EXTRA_VOICE)
        if (intent?.action == VOICE_ASSIST || intent?.action == WEB_SEARCH) leftKeyPending = true
    }

    /** The left key under the screen arrives as a voice-assist request (see HardKeys). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // the hang-up key (and Home) arrive as a home request: from any screen of ours that means the idle screen
        if (intent.hasCategory(Intent.CATEGORY_HOME) && !intent.hasExtra(EXTRA_DIAL) && intent.action == Intent.ACTION_MAIN) { model.goHome(); refresh() }
        if (intent.hasExtra(EXTRA_DIAL)) pendingDial = intent.getStringExtra(EXTRA_DIAL)
        if (intent.hasExtra(EXTRA_VOICE)) pendingVoice = intent.getStringExtra(EXTRA_VOICE)
        if (io.github.durkimat.phoneguard.BuildConfig.DEBUG) debugExtras(intent)
        // onResume follows and resets to the home screen, so remember the key and apply it after that
        if (intent.action == VOICE_ASSIST || intent.action == WEB_SEARCH) leftKeyPending = true
    }

    private var pendingDial: String? = null
    private var pendingVoice: String? = null
    private val f2 = io.github.durkimat.phoneguard.core.F2Gesture()
    private fun f2Do(outs: List<io.github.durkimat.phoneguard.core.F2Gesture.Out>) { outs.forEach { io.github.durkimat.phoneguard.keys.F2Actions.run(this, it) } }
    private val f2Timer = Runnable {
        f2Do(f2.timer(android.os.SystemClock.uptimeMillis(), io.github.durkimat.phoneguard.keys.F2Actions.policy(this)))
        f2Schedule()
    }
    private fun f2Schedule() {
        ui.removeCallbacks(f2Timer)
        val d = f2.deadline
        if (d >= 0) ui.postDelayed(f2Timer, (d - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0)) else io.github.durkimat.phoneguard.keys.Proximity.release(this)
    }
    private var leftKeyPending = false
    /** True from the moment the launcher is hidden (another app, one of our own screens, a call, the screen off) until it shows again. */
    private var wasStopped = false
    /** The mode in force when the launcher was hidden. */
    private var modeWhenLeft: io.github.durkimat.phoneguard.core.Effective? = null
    private fun modeNow() = io.github.durkimat.phoneguard.core.Engine.effective(Store.config(this), Store.boost(this), io.github.durkimat.phoneguard.Clock.now())

    override fun onStop() {
        wasStopped = true; modeWhenLeft = modeNow()
        model.pauseGames() // coming back lands on the game: it must wait for the player
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        inFront = true; current = this
        if (model.screen == Screen.LOCAL || model.screen == Screen.LOCALNAMES || model.screen == Screen.LOCALTRACKS) loadLibrary() // songs may have been copied while we were away
        ui.removeCallbacks(homeTick); ui.post(homeTick)
        if (model.lockSet && !model.lockParentReady) lockPush() // back from confirming the PIN: the token may be active now
        try { getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(netWatch) } catch (_: Exception) { }
        remoteVolume = { up -> remoteVolumeStep(up) }
        remoteVolumePeek = { remoteVolumeNow() }
        // The launcher keeps its place while it is hidden, so Back retraces the way (docs/navigation-rules.md). Home is asked for
        // by name (the Home and hang-up keys, see onNewIntent). Two documented exceptions go Home here: the mode changed while we
        // were hidden (the screen we were on may not be allowed now), and the left key pressed in another app (it means "our menu").
        if (wasStopped) { if (modeNow() != modeWhenLeft || leftKeyPending) model.goHome(); wasStopped = false }
        applyLook() // a wallpaper may have been chosen while another screen was in front
        loadSpeedDials()
        io.github.durkimat.phoneguard.backup.Backup.onRestored = { ui.post { if (!isDestroyed) { applyLook(); loadSpeedDials(); loadClock(); invalidate(D.CONTACTS or D.CONVOS or D.CALLS or D.INFO); refresh() } } }
        takePicked()
        showAnnouncementNow()
        model.stickersAvailable = !assets.list("stickers").isNullOrEmpty()
        model.voiceOn = voiceAllowed()
        model.photosAllowed = LauncherData.cameraAllowed(this)
        loadClock()
        // texts and calls too: a read made just after the phone started can come back short, and nothing else would ask again until a new one arrived
        dirty.getAndUpdate { it or D.INFO or D.APPS or D.CONVOS or D.CALLS } // the mode, packages and connections may have changed while another app was in front
        refresh()
        pendingDial?.let { model.startDial(it); pendingDial = null; refresh() }
        pendingVoice?.let { pendingVoice = null; voiceAction(it) }
        // debug builds only, for the emulator: `am start -S -n ... --es pg_where_demo 1` shows a made-up journey on the map; `--es pg_where_dot "51.7525,-0.3340,90"` puts the dot (lat,lon,heading)
        if (io.github.durkimat.phoneguard.BuildConfig.DEBUG) debugExtras(intent)
        // mail is looked at when the launcher comes to the front, at most every 15 minutes, and never in a mode that hides it (School)
        if (LauncherData.musicShown(this) && io.github.durkimat.phoneguard.mail.Mail.account(this) != null) mailSync(false, mailEveryMin())
        // debug builds only: `am start -S -n ... --es pg_mail_demo 1` sets up the made-up mailbox so the mail screens can be tried without an account
        if (io.github.durkimat.phoneguard.BuildConfig.DEBUG && intent?.getStringExtra("pg_mail_demo") != null) {
            intent.removeExtra("pg_mail_demo")
            Thread { io.github.durkimat.phoneguard.mail.Mail.setup(this, io.github.durkimat.phoneguard.mail.MailAccount("demo@demo.local", imapHost = "demo", smtpHost = "demo"), ""); ui.post { mailPush(); refresh() } }.start()
        }
        if (leftKeyPending) { leftKeyPending = false; perform(model.onKey(Key.SOFT_LEFT, -1)) }
        if (model.screen == Screen.ABOUT) ui.post(aboutTick)
        registerReceiver(changes, IntentFilter().apply {
            addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED); addAction(android.bluetooth.BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED); addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package")
        }.also { f -> f.addAction(Intent.ACTION_TIME_CHANGED) }, Context.RECEIVER_EXPORTED)
        ui.postDelayed(tick, 20_000)
    }

    override fun onPause() {
        previewStop()
        inFront = false; if (current === this) current = null
        voiceStart?.let { ui.removeCallbacks(it); voiceStart = null }
        io.github.durkimat.phoneguard.where.WhereTracker.stop(this); window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (model.voiceState == 1) { voiceCancelled = true; voiceCap?.cancel(); model.voiceState = 0 }
        try { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(netWatch) } catch (_: Exception) { }
        remoteVolume = null
        remoteVolumePeek = null
        if (model.screen in netScreens) Thread { io.github.durkimat.phoneguard.LocationLock.giveBack(this) }.start() // leaving the app: the lent location switch goes back
        ui.removeCallbacks(tick)
        try { unregisterReceiver(changes) } catch (_: Exception) { }
        super.onPause()
    }

    /** Whether the word list knows a word (so a capital on an unknown word at the start of a message is read as a name). */
    private fun knownWord(w: String): Boolean = words?.exact(WordList.keyOf(w))?.any { it.equals(w, true) } ?: true

    /** The word list is read off the main thread, so the launcher opens at once and gains predictive text a moment later. */
    private fun loadWords() {
        if (words != null) { model.predictor = words; return }
        Thread {
            try {
                val list = WordList.parse(assets.open("words/words-en-gb.txt").bufferedReader().use { it.readText() })
                words = list
                val learned = io.github.durkimat.phoneguard.whatsapp.LearnedStore.get(this)
                // the names of the people in the phone's Contacts are suggested from the start
                for (ct in LauncherData.contacts(this)) for (part in ct.name.split(' ', '-')) learned.seed(part)
                val predictor = LearningPredictor(list, learned)
                ui.post { model.predictor = predictor; refresh() }
            } catch (e: Exception) { Log.log(this, "launcher: word list failed: ${e.javaClass.simpleName}") }
        }.start()
    }

    private fun loadSpeedDials() {
        val kept = createDeviceProtectedStorageContext().getSharedPreferences("kept", MODE_PRIVATE)
        model.speedDials = (2..9).mapNotNull { d -> kept.getString("speed_$d", null)?.let { d to it } }.toMap()
    }

    /** Works out the look to show (the phone's own choices, a parent's laid over them) and, if that needs another skin, swaps it in. */
    private fun applyLook() {
        val parent = io.github.durkimat.phoneguard.Store.config(this)?.look
        val l = Look.resolve(Look.own(this), parent)
        lockedLook = Look.locked(parent)
        val theme = usable(l.theme)
        model.theme = theme; model.font = l.font; model.menuStyle = l.menuStyle; model.accent = l.accent; model.style = l.style
        model.wallPhotoThere = io.github.durkimat.phoneguard.calm.Walls.photoThere(this)
        val wanted = Themes.byId(theme).skin
        if (wanted != skinKind) {
            skinKind = wanted; skin = newSkin(skinKind)
            if (contentSet) { setContentView(skin.create(this)); lastInfo?.let { skin.render(model, it) } }
        }
        applyBarColour()
    }

    private fun applyBarColour() {
        val t = Themes.byId(model.theme)
        val paper = (if (t.skin == "calm") io.github.durkimat.phoneguard.calm.CalmState.ready?.plan?.paper else null) ?: t.lcd
        window.statusBarColor = paper; window.navigationBarColor = paper
        window.decorView.systemUiVisibility = if (android.graphics.Color.luminance(paper) > 0.5f) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
    }

    /** The choice was saved, but a parent is holding that setting, so say why the screen did not change. */
    private fun heldNote(key: String) { if (key in lockedLook) model.notify("Set by a parent") }

    private fun prefs() = createDeviceProtectedStorageContext().getSharedPreferences("launcher", Context.MODE_PRIVATE)

    private val waChanged: () -> Unit = { invalidate(D.WA or D.INFO) }

    private val torchChanged: () -> Unit = { ui.post { redraw() } }
    /**
     * Once a second on the Music screen: only the player is looked at (off the main thread) and the screen is redrawn with the
     * home information from the last full refresh. A full refresh queries the call log, messages and contacts, which made the
     * scrolling titles stick every second.
     */
    @Volatile private var lastInfo: HomeInfo? = null
    @Volatile private var musicBusy = false
    /** Wi-Fi and Bluetooth lists: looked at every few seconds while one of those screens is open, then redrawn without a full refresh. */
    private val netScreens = setOf(Screen.WIFI, Screen.WIFINET, Screen.BT, Screen.BTDEV)
    @Volatile private var netBusy = false
    private val netTick = object : Runnable {
        override fun run() {
            if (model.screen !in netScreens) { io.github.durkimat.phoneguard.net.BluetoothControl.stopSearch(this@LauncherActivity); Thread { io.github.durkimat.phoneguard.LocationLock.giveBack(this@LauncherActivity) }.start(); return }
            if (!netBusy) Thread { loadNet() }.start()
            ui.postDelayed(this, 3500)
        }
    }
    private fun startNetTick() { ui.removeCallbacks(netTick); ui.post(netTick) }

    private fun loadNet() {
        netBusy = true
        try {
            val wifi = model.screen == Screen.WIFI || model.screen == Screen.WIFINET
            if (wifi) {
                val c = io.github.durkimat.phoneguard.net.WifiControl
                io.github.durkimat.phoneguard.LocationLock.borrow(this)
                c.scan(this)
                val on = c.enabled(this); val nets = if (on) c.list(this) else emptyList()
                ui.post { model.wifiOn = on; model.wifiNets = nets; model.wifiSel = model.wifiSel?.let { s -> nets.firstOrNull { it.ssid == s.ssid } ?: s }; lastInfo?.let { skin.render(model, it) } }
            } else {
                val c = io.github.durkimat.phoneguard.net.BluetoothControl
                val on = c.enabled(this); val devs = if (on) c.list(this) else emptyList()
                ui.post { model.btOn = on; model.btDevs = devs; model.btSel = model.btSel?.let { s -> devs.firstOrNull { it.address == s.address } ?: s }; lastInfo?.let { skin.render(model, it) } }
            }
        } finally { netBusy = false }
    }

    private fun netNotice(m: String) { ui.post { if (m.isNotEmpty()) { model.notify(m); ui.removeCallbacks(hideNotice); ui.postDelayed(hideNotice, 1_500) }; lastInfo?.let { skin.render(model, it) } } }

    private val musicTick = Runnable {
        if (model.screen != Screen.MUSIC) return@Runnable
        if (!musicBusy) {
            musicBusy = true
            val prov = model.provider
            Thread {
                try {
                    val now = nowPlaying(prov)
                    runOnUiThread {
                        if (model.screen == Screen.MUSIC) {
                            model.music = now
                            model.sleepLabel = io.github.durkimat.phoneguard.music.SleepTimer.label()
                            lastInfo?.let { skin.render(model, it) }
                        }
                    }
                } finally { musicBusy = false }
            }.start()
        }
        ui.postDelayed(this.musicTickRef(), 1000)
    }
    private fun musicTickRef(): Runnable = musicTick
    private val sp = io.github.durkimat.phoneguard.music.Spotify
    @Volatile private var spPlayer: io.github.durkimat.phoneguard.music.SpPlayer? = null
    private var spPolledAt = 0L
    @Volatile private var spPolling = false

    /** The phone's own name as Spotify may list it, used to point out "this phone" among the devices. */
    private fun thisPhone(d: io.github.durkimat.phoneguard.music.SpDevice): Boolean {
        val names = listOfNotNull(android.provider.Settings.Global.getString(contentResolver, "device_name"), android.os.Build.MODEL, android.os.Build.DEVICE).map { it.lowercase() }
        return d.name.lowercase() in names || (d.type.equals("Smartphone", true) && names.any { d.name.lowercase().contains(it) })
    }

    /** What the Now playing screen shows: Spotify's view of the account when signed in (it knows where playback is), else the music app's own session. */
    private val ctxNames = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** After play or pause the state we expect, held for a few seconds: Spotify still reports the old state for a moment and the symbol would flip back and forth. */
    private var playHold: Pair<Boolean, Long>? = null

    private fun nowPlaying(p: Provider): io.github.durkimat.phoneguard.music.MusicInfo {
        if (p == Provider.RADIO) return radioInfo() ?: io.github.durkimat.phoneguard.music.MusicInfo.NONE.copy(volumePct = io.github.durkimat.phoneguard.music.MusicController.volumePct(this), source = "radio")
        if (p == Provider.LOCAL) return localInfo() ?: io.github.durkimat.phoneguard.music.MusicInfo.NONE.copy(volumePct = io.github.durkimat.phoneguard.music.MusicController.volumePct(this), source = "local")
        var m = spotifyOrLocal()
        seekHold?.let { (to, at) ->
            val now = System.currentTimeMillis()
            if (now - at < 3000) m = m.copy(positionMs = (to + (if (m.playing) now - at else 0L)).coerceAtMost(if (m.durationMs > 0) m.durationMs else Long.MAX_VALUE)) else seekHold = null
        }
        val h = playHold ?: return m
        if (System.currentTimeMillis() > h.second || m.playing == h.first) { if (m.playing == h.first) playHold = null; return m }
        return m.copy(playing = h.first)
    }

    /** What the home screen's Now playing line shows: the provider that is playing, else one that is paused (Spotify only when it is on this phone); null when music is off in the mode or nothing qualifies. */
    private fun homeNowPlaying(): io.github.durkimat.phoneguard.music.MusicInfo? = try {
        if (!LauncherData.musicShown(this) || !io.github.durkimat.phoneguard.core.Engine.effective(Store.config(this), Store.boost(this), io.github.durkimat.phoneguard.Clock.now()).nowStrip) null else {
            val (playing, status) = providerStates()
            if (status[Provider.SPOTIFY] == 2) io.github.durkimat.phoneguard.music.MusicStop.spotifyDismissed = false
            // the one playing first, then paused ones; Spotify only when it is on THIS phone (on another device it is for the Now playing screen alone)
            (listOfNotNull(playing) + status.entries.filter { it.value == 1 }.map { it.key }).distinct()
                .filter { prov -> prov != Provider.SPOTIFY || !io.github.durkimat.phoneguard.music.MusicStop.spotifyDismissed || status[Provider.SPOTIFY] == 2 } // a stopped Spotify stays off Home until it plays again
                .firstNotNullOfOrNull { prov -> nowPlaying(prov).takeIf { it.active && (it.title.isNotBlank() || it.artist.isNotBlank() || it.station.isNotBlank()) && (it.source == "radio" || it.thisPhone) } }
        }
    } catch (_: Exception) { null }

    /** The song from the phone's own files as Now playing shows it, or null when none is chosen. */
    private fun localInfo(): io.github.durkimat.phoneguard.music.MusicInfo? {
        val t = io.github.durkimat.phoneguard.music.LocalMusic.track ?: return null
        val s = io.github.durkimat.phoneguard.music.LocalMusic.state
        return io.github.durkimat.phoneguard.music.MusicInfo(true, MY_MUSIC, t.title, t.artist, t.album, s.playing, io.github.durkimat.phoneguard.music.LocalMusic.position(), s.durationMs, io.github.durkimat.phoneguard.music.MusicController.volumePct(this),
            shuffle = s.shuffle, repeat = s.repeat, from = s.from, source = "local")
    }

    /** Copying from a home server has moved on. */
    private val homeCopyChanged: () -> Unit = {
        model.homeCopied(io.github.durkimat.phoneguard.music.HomeLibrary.progress, io.github.durkimat.phoneguard.music.HomeLibrary.copying)
        if (!io.github.durkimat.phoneguard.music.HomeLibrary.copying) { model.notify(io.github.durkimat.phoneguard.music.HomeLibrary.progress); loadLibrary() }
        redraw()
    }

    private fun loadLibrary() {
        Thread {
            val read = io.github.durkimat.phoneguard.music.LocalMusic.library(this); val free = io.github.durkimat.phoneguard.music.LocalMusic.freeBytes()
            ui.post { model.libraryRead(read, free); redraw() }
        }.start()
    }

    private var deletingSong = 0L
    /** Android shows its own "allow delete?" for a file copied in from a computer, which is the confirmation. */
    private fun deleteSong(id: Long) {
        deletingSong = id
        try { startIntentSenderForResult(android.provider.MediaStore.createDeleteRequest(contentResolver, listOf(io.github.durkimat.phoneguard.music.LocalMusic.uri(id))).intentSender, DELETE_SONG, null, 0, 0, 0) }
        catch (e: Exception) { Log.log(this, "music: ${e.javaClass.simpleName} deleting"); model.notify("Cannot delete"); redraw() }
    }

    @Deprecated("the platform's own result call: this activity is not a ComponentActivity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        if (requestCode != DELETE_SONG) { super.onActivityResult(requestCode, resultCode, data); return }
        if (resultCode != RESULT_OK) return
        io.github.durkimat.phoneguard.music.LocalMusic.removed(this, deletingSong)
        model.notify("Deleted"); redraw(); loadLibrary()
    }

    private fun usbTransfer() {
        if (getSystemService(android.os.UserManager::class.java).hasUserRestriction(android.os.UserManager.DISALLOW_USB_FILE_TRANSFER)) { model.notify("Blocked by a parent"); redraw(); return }
        // Android's USB screen itself is closed to apps; its "Connected devices" page is open and has a USB row while a cable is in
        try { startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).setPackage("com.android.settings").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { Log.log(this, "music: usb screen ${e.javaClass.simpleName}"); model.notify("Cannot open USB settings"); redraw() }
    }

    /** The radio's state as Now playing shows it, or null when no station has been chosen. */
    private fun radioInfo(): io.github.durkimat.phoneguard.music.MusicInfo? {
        if (!io.github.durkimat.phoneguard.music.Radio.active) return null
        val st = io.github.durkimat.phoneguard.music.Radio.state
        val connecting = st.buffering && !st.playing
        val status = if (st.error.isNotEmpty()) st.error else if (connecting) "Connecting..." else ""
        // one mapping for every screen: the song is the title and the artist the artist (separate fields where the station gives them, else the stream's one text line unsplit as the title)
        return io.github.durkimat.phoneguard.music.MusicInfo(true, "Internet Radio", status.ifEmpty { st.song.ifEmpty { st.nowPlaying } }, if (status.isEmpty()) st.songArtist else "", "", st.playing || connecting,
            if (st.playing) System.currentTimeMillis() - st.startedAt else 0L, 0L, io.github.durkimat.phoneguard.music.MusicController.volumePct(this), source = "radio", buffering = connecting, station = st.station, streamUrl = st.url)
    }

    /** What is playing, and each provider's state for the Music menu (0 idle, 1 paused, 2 playing), from what is already known (nothing is polled here). */
    private fun providerStates(): Pair<Provider?, Map<Provider, Int>> {
        val radio = if (io.github.durkimat.phoneguard.music.Radio.playing) 2 else if (io.github.durkimat.phoneguard.music.Radio.active) 1 else 0
        val sp = try {
            val local = io.github.durkimat.phoneguard.music.MusicController.info(this)
            val p = spPlayer
            if (local.playing || p?.playing == true) 2 else if (local.active || p != null) 1 else 0
        } catch (_: Exception) { 0 }
        val own = if (io.github.durkimat.phoneguard.music.LocalMusic.playing) 2 else if (io.github.durkimat.phoneguard.music.LocalMusic.active) 1 else 0
        return (if (radio == 2) Provider.RADIO else if (own == 2) Provider.LOCAL else if (sp == 2) Provider.SPOTIFY else null) to mapOf(Provider.RADIO to radio, Provider.LOCAL to own, Provider.SPOTIFY to sp)
    }

    private fun spotifyOrLocal(): io.github.durkimat.phoneguard.music.MusicInfo {
        val local = io.github.durkimat.phoneguard.music.MusicController.info(this)
        if (!sp.signedIn(this)) return local
        val now = System.currentTimeMillis()
        if (!spPolling && now - spPolledAt > 3000) {
            spPolling = true; spPolledAt = now
            Thread { try { spPlayer = sp.player(this) } finally { spPolling = false }; if (model.screen == Screen.MUSICMENU || model.screen == Screen.MUSIC) ui.post { invalidate(D.INFO); refresh() } }.start() // the answer is drawn as soon as it arrives (Now playing used to wait for the next tick)
        }
        val p = spPlayer ?: return local
        val mine = thisPhone(io.github.durkimat.phoneguard.music.SpDevice(p.deviceId, p.deviceName, p.deviceType, true, p.volume))
        val kind = p.context.split(":").getOrNull(1).orEmpty()
        val name = ctxNames[p.context]
        if (p.context.isNotEmpty() && name == null && ctxNames.putIfAbsent(p.context, "") == null) Thread { ctxNames[p.context] = sp.contextName(this, p.context) }.start()
        val from = if (!name.isNullOrEmpty() && kind in setOf("playlist", "artist")) kind.replaceFirstChar { it.uppercase() } + ": " + name else ""
        return io.github.durkimat.phoneguard.music.MusicInfo(true, "Spotify", p.title, p.artist, p.album, p.playing, p.position(now), p.durationMs, if (mine) local.volumePct else p.volume, p.deviceName, mine, p.shuffle, p.repeat, from, artUrl = p.image, art = if (mine && p.image.isEmpty()) local.art else null)
    }
    /** The Wi-Fi symbol follows the connection as it comes and goes. */
    private val netWatch = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) { invalidate(D.INFO) }
        override fun onLost(network: android.net.Network) { invalidate(D.INFO) }
    }
    private val notesChanged: () -> Unit = { invalidate(D.INFO) }

    override fun onDestroy() { try { contentResolver.unregisterContentObserver(sms); contentResolver.unregisterContentObserver(callLog); contentResolver.unregisterContentObserver(contactsObs); contentResolver.unregisterContentObserver(calObs) } catch (_: Exception) { }; loader.shutdown(); io.github.durkimat.phoneguard.music.Radio.offChange(radioChanged); io.github.durkimat.phoneguard.music.LocalMusic.offChange(radioChanged); WhatsApp.offChange(waChanged); io.github.durkimat.phoneguard.keys.Torch.offChange(torchChanged); io.github.durkimat.phoneguard.LocationMark.offChange(torchChanged); io.github.durkimat.phoneguard.notes.Notes.offChange(notesChanged); super.onDestroy() }

    private val gameStep = object : Runnable {
        override fun run() {
            gameScheduled = false
            if (model.gameTick() == Action.Redraw) { saveBest(); redraw() }
        }
    }
    private var gameScheduled = false

    /** While snake is running, step it on a timer; the timer stops by itself when the game is paused, over or left. */
    private fun scheduleGame() {
        val d = model.gameDelayMs()
        if (d != null && !gameScheduled) { gameScheduled = true; ui.postDelayed(gameStep, d) }
    }

    private fun saveBest() {
        val p = prefs()
        if (model.snakeBest > p.getInt("snake_best", 0)) p.edit().putInt("snake_best", model.snakeBest).apply()
        if (model.shooterBest > p.getInt("shooter_best", 0)) p.edit().putInt("shooter_best", model.shooterBest).apply()
        if (model.pairsBest > 0 && (p.getInt("pairs_best", 0) == 0 || model.pairsBest < p.getInt("pairs_best", 0))) p.edit().putInt("pairs_best", model.pairsBest).apply()
    }

    private val hideNotice = Runnable { if (model.notice == announced) announcementSeen(); model.clearNotice(); redraw() } // shown its full time: read

    /*
     * Data for the screens is read once and kept: reading contacts, messages, the call log, WhatsApp and the app list took a quarter of a
     * second on the main thread, and every key press and every timer did it again. Now each group is read on a background thread, and
     * only when it has changed (a content observer, WhatsApp, a package or the clock says so). Redrawing never reads anything.
     */
    private object D { const val INFO = 1; const val CONTACTS = 2; const val CALLS = 4; const val CONVOS = 8; const val WA = 16; const val APPS = 32; const val SCREEN = 64; const val ALL = 127 }
    private val dirty = java.util.concurrent.atomic.AtomicInteger(D.ALL)
    private val loader = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "launcher-data").apply { priority = Thread.NORM_PRIORITY - 1 } }
    @Volatile private var loading = false
    private var loadedScreen: Screen? = null
    private val reloadSoon = Runnable { load() }

    /** Something changed: read these groups again soon (a burst of changes becomes one read). Safe from any thread. */
    private fun invalidate(bits: Int) {
        dirty.getAndUpdate { it or bits }
        if (inFront) { ui.removeCallbacks(reloadSoon); ui.postDelayed(reloadSoon, 150) }
    }

    /** Draws the screen from what is held. Reads nothing. */
    private fun redraw() {
        ui.removeCallbacks(hideNotice)
        scheduleGame()
        model.notice?.let { ui.postDelayed(hideNotice, if (it == announced) 6_000L else (it.length * 70L).coerceIn(1_500L, 5_000L)) } // longer words, and news about an update, take longer to read
        // the picture for what is playing is only looked for while Now playing is on screen
        model.art = if (model.screen == Screen.MUSIC) demoArt ?: io.github.durkimat.phoneguard.music.ArtLoader.want(this, model.music) { redraw() } else null
        if (demoHome) fillDemoHome()
        lastInfo?.let { skin.render(model, it) }
    }

    /** Debug builds only: `--es pg_home_demo 1` fills every part of Home with made-up things, to check its spacing. */
    private var demoHome = false
    private fun fillDemoHome() {
        val was = lastInfo ?: return
        val now = System.currentTimeMillis()
        val view = io.github.durkimat.phoneguard.core.DataView(5_200_000_000L, 10_000_000_000L, 10)
        val badges = listOf(Badge(BadgeKind.WHATSAPP, 12), Badge(BadgeKind.SMS, 4), Badge(BadgeKind.MISSED, 1))
        model.weather = WeatherData(14, 3, true, (0..11).map { WeatherHour(java.text.SimpleDateFormat("HH", java.util.Locale.UK).format(java.util.Date(now + it * 3_600_000L)) + ":00", 14, if (it > 2) 61 else 3, 1.2, 80) }, listOf(WeatherDay("2026-11-29", 61, 16, 9)), now)
        model.badges = badges; model.dataView = view; model.setNowPages(listOf("music", "event"))
        lastInfo = was.copy(dataView = view, badges = badges, alarmText = "07:00",
            nowPlaying = io.github.durkimat.phoneguard.music.MusicInfo(true, "Spotify", "Paper Boats", "The Example Band", "", true, 60_000, 200_000, 40),
            nextEvents = listOf(NextEvent("15:00", "Dentist")))
    }

    /** Draws now, and reads again whatever has changed (in the background). */
    /** Debug builds only: the made-up Navigate journey and dot (see WhereDemo). The dot is kept and put back on every redraw, so nothing else can clear it. */
    private var demoDot: Triple<Double?, Double?, Float?>? = null
    /** Debug builds only: `--es pg_art_demo cover|spotify|logo` shows a made-up picture on Now playing (the emulator has no internet). */
    private var demoArt: io.github.durkimat.phoneguard.music.Art? = null
    private fun debugExtras(i: Intent?) {
        i ?: return
        i.getStringExtra("pg_live_demo")?.let { v -> // "ring" or "message": runs one live command as if the companion had sent it
            i.removeExtra("pg_live_demo")
            val cmd = io.github.durkimat.phoneguard.core.AppCmd("demo" + System.currentTimeMillis(), v, "", "", "", "", 0, at = System.currentTimeMillis(), seconds = 15, from = "Dad", text = "Tea is ready, come downstairs when you can please")
            val app = applicationContext
            Thread { io.github.durkimat.phoneguard.live.LiveCommands.run(app, listOf(cmd), { false }) { _, st, d -> android.util.Log.i("pg-demo", "$st $d") } }.start()
        }
        i.getStringExtra("pg_update_demo")?.let { v -> // "id;address;sha256;size;name"
            i.removeExtra("pg_update_demo"); val p = v.split(';')
            if (p.size == 5) io.github.durkimat.phoneguard.AppInstaller.debugRun(this, io.github.durkimat.phoneguard.core.AppCmd(p[0], "update", packageName, p[4], p[1], p[2], p[3].toLongOrNull() ?: 0))
        }
        i.getStringExtra("pg_appupdate_demo")?.let { v -> // "id;package;address;sha256;size"
            i.removeExtra("pg_appupdate_demo"); val p = v.split(';')
            if (p.size == 5) io.github.durkimat.phoneguard.AppInstaller.debugRun(this, io.github.durkimat.phoneguard.core.AppCmd(p[0], "appupdate", p[1], p[1], p[2], p[3], p[4].toLongOrNull() ?: 0))
        }
        if (i.getStringExtra("pg_home_demo") != null) { i.removeExtra("pg_home_demo"); demoHome = true }
        i.getStringExtra("pg_art_demo")?.let { kind ->
            i.removeExtra("pg_art_demo"); io.github.durkimat.phoneguard.music.Spectrum.showDemo()
            val logo = kind == "logo"
            val b = android.graphics.Bitmap.createBitmap(300, if (logo) 140 else 300, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(b); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            if (!logo) { p.shader = android.graphics.LinearGradient(0f, 0f, 300f, 300f, 0xFFF3A05A.toInt(), 0xFF2E3F8F.toInt(), android.graphics.Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 300f, 300f, p); p.shader = null; p.color = 0xFFFFE8C2.toInt(); cv.drawCircle(196f, 112f, 58f, p) }
            p.color = if (logo) 0xFFB01030.toInt() else -1; p.textSize = if (logo) 40f else 34f; p.isFakeBoldText = true; p.textAlign = android.graphics.Paint.Align.CENTER
            cv.drawText(if (logo) "HARBOUR FM" else "PAPER BOATS", 150f, if (logo) 92f else 262f, p)
            demoArt = io.github.durkimat.phoneguard.music.Art(b, when (kind) { "spotify" -> io.github.durkimat.phoneguard.music.ArtKind.SPOTIFY; "logo" -> io.github.durkimat.phoneguard.music.ArtKind.LOGO; else -> io.github.durkimat.phoneguard.music.ArtKind.COVER })
        }
        if (i.getStringExtra("pg_wa_demo") != null) { i.removeExtra("pg_wa_demo"); WhatsApp.loadDemo(this); invalidate(D.WA or D.INFO) }
        i.getStringExtra("pg_wa_revoke")?.let { i.removeExtra("pg_wa_revoke"); WhatsApp.revoke(this, "gdemo", it); invalidate(D.WA or D.INFO) }
        if (i.getStringExtra("pg_where_demo") != null) { i.removeExtra("pg_where_demo"); demoDot = null; model.loadWhereDemo() }
        i.getStringExtra("pg_where_dot")?.let { v ->
            i.removeExtra("pg_where_dot"); val p = v.split(',')
            if (p.size >= 2) demoDot = Triple(p[0].trim().toDoubleOrNull(), p[1].trim().toDoubleOrNull(), p.getOrNull(2)?.trim()?.toFloatOrNull())
        }
        refresh()
    }

    /** The "Navigate" map is open: follow the child's position and heading, and keep the screen on. Both stop when the map is left. Safe to call on every redraw. */
    private fun trackWhere() {
        val on = model.screen == Screen.WHEREMAP
        if (on != mapWasOn) { mapWasOn = on; if (on) io.github.durkimat.phoneguard.where.TileMap.begin(this) else io.github.durkimat.phoneguard.where.TileMap.release() }
        if (on && model.whereDemo) { window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); demoDot?.let { model.setWhereFix(it.first, it.second, it.third) }; wantTiles(); return }
        if (on) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            io.github.durkimat.phoneguard.where.WhereTracker.start(this) { fix, heading -> ui.post { model.setWhereFix(fix?.lat, fix?.lon, heading); wantTiles(); invalidate(D.SCREEN); redraw() } }
            wantTiles()
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            io.github.durkimat.phoneguard.where.WhereTracker.stop(this)
            if (model.whereDot != null) model.clearWhereFix()
        }
    }

    private var mapWasOn = false

    /** Asks for the map pictures the open map needs (those not already held); each arrival redraws it. */
    private fun wantTiles() {
        val t = model.whereMapTiles
        if (t.isNotEmpty()) io.github.durkimat.phoneguard.where.TileMap.want(this, t) { ui.post { if (model.screen == Screen.WHEREMAP) { invalidate(D.SCREEN); redraw() } } }
    }

    /** A running timer's time left under the clock on Home: redrawn once a second while Home is showing and the screen is on, otherwise nothing runs. */
    private val homeTick = object : Runnable {
        override fun run() {
            val end = lastInfo?.timerEndAt ?: 0L
            if (inFront && model.screen == Screen.HOME && end > io.github.durkimat.phoneguard.Clock.now() && getSystemService(android.os.PowerManager::class.java).isInteractive) {
                redraw(); ui.postDelayed(this, 1000L - io.github.durkimat.phoneguard.Clock.now() % 1000L + 20L)
            }
        }
    }

    private val clockTick = object : Runnable {
        override fun run() { if (inFront && (model.screen == Screen.TIMER || model.screen == Screen.STOPWATCH)) { redraw(); ui.postDelayed(this, if (model.screen == Screen.STOPWATCH) 100 else 500) } }
    }

    private val soundStreams = intArrayOf(android.media.AudioManager.STREAM_RING, android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.STREAM_VOICE_CALL)

    /** The Sound screens' view of the phone: the ringer, whether the mode in force fixes it, and the four volume steps. */
    private fun soundInfo(): LauncherModel.SoundInfo {
        val am = getSystemService(android.media.AudioManager::class.java)
        val nm = getSystemService(android.app.NotificationManager::class.java)
        val total = try { nm.currentInterruptionFilter == android.app.NotificationManager.INTERRUPTION_FILTER_NONE } catch (_: Exception) { false }
        val ringer = if (total) 3 else io.github.durkimat.phoneguard.alarm.SoundLevels.effective(this)
        val cfg = io.github.durkimat.phoneguard.Store.config(this)
        val eff = io.github.durkimat.phoneguard.core.Engine.effective(cfg, io.github.durkimat.phoneguard.Store.boost(this), io.github.durkimat.phoneguard.Clock.now())
        val locked = if (eff.sound == "normal") null else io.github.durkimat.phoneguard.core.Engine.modeDef(cfg, eff.modeId).name + " mode keeps the phone " + (if (eff.sound == "silent") "silent" else "on vibrate") + ". Alarms can still ring."
        return LauncherModel.SoundInfo(ringer, locked, soundStreams.mapIndexed { i, st ->
            val lv = io.github.durkimat.phoneguard.alarm.SoundLevels
            if (i < 2) { val p = lv.pos(this, if (i == 0) lv.RING else lv.MSG); LauncherModel.Vol(p, lv.MAX, p, lv.MAX) } // the row shows the same blocks as the volume bar
            else { val max = am.getStreamMaxVolume(st).coerceAtLeast(1); val cells = minOf(max, 10); val p = Math.round(am.getStreamVolume(st) * cells / max.toFloat()); LauncherModel.Vol(p, cells, p, cells) }
        }, listOf(io.github.durkimat.phoneguard.alarm.SoundLevels.vibrates(this, io.github.durkimat.phoneguard.alarm.SoundLevels.RING), io.github.durkimat.phoneguard.alarm.SoundLevels.vibrates(this, io.github.durkimat.phoneguard.alarm.SoundLevels.MSG)))
    }

    private fun setRinger(i: Int) {
        val am = getSystemService(android.media.AudioManager::class.java)
        val nm = getSystemService(android.app.NotificationManager::class.java)
        try {
            val access = nm.isNotificationPolicyAccessGranted
            if (access && nm.currentInterruptionFilter != android.app.NotificationManager.INTERRUPTION_FILTER_ALL) nm.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
            io.github.durkimat.phoneguard.alarm.SoundLevels.setChoice(this, i)
            am.ringerMode = when (i) { 0 -> android.media.AudioManager.RINGER_MODE_NORMAL; 2 -> android.media.AudioManager.RINGER_MODE_VIBRATE; else -> if (access) android.media.AudioManager.RINGER_MODE_SILENT else android.media.AudioManager.RINGER_MODE_VIBRATE }
            if (i == 3 && !access) model.notify("Silent needs Do Not Disturb access: vibrate set")
            if (i == 0) io.github.durkimat.phoneguard.alarm.SoundLevels.pin(this)
            Log.log(this, "sound: ringer set to ${io.github.durkimat.phoneguard.core.RingLadder.word(i) ?: "RING"} on the phone")
        } catch (e: Exception) { Log.log(this, "sound: ringer ${e.javaClass.simpleName}"); model.notify("This phone would not change that") }
        refresh()
    }

    /** Ringtone and Messages (0, 1) are our own levels (see SoundLevels); Media and Phone call (2, 3) set their system stream, one bar a step. */
    private var sampleRun = Runnable { }

    private fun setVolume(which: Int, v: Int) {
        val am = getSystemService(android.media.AudioManager::class.java)
        try {
            val lv = io.github.durkimat.phoneguard.alarm.SoundLevels
            val tones = io.github.durkimat.phoneguard.alarm.ToneStore
            val usage = intArrayOf(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE, android.media.AudioAttributes.USAGE_NOTIFICATION, android.media.AudioAttributes.USAGE_MEDIA, android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)[which]
            val slot = if (which == 0) "ring" else if (which == 1) "sms" else ""
            var gain = 1.0
            if (which < 2) {
                // a level can only be applied to a tune we supply: the phone's own sound is replaced by a default one the first time
                if (tones.pick(this, slot) == "stock") { val d = if (which == 1) "pair" else "chime"; tones.set(this, slot, d); model.notify("${if (which == 0) "Ringtone" else "Message tone"} is now ${io.github.durkimat.phoneguard.alarm.Tones.byId(d).name}, so its volume can be set") }
                lv.setPos(this, slot, v); gain = lv.gainAt(v)
                lv.pin(this); Thread { tones.levelChanged(this, slot) }.start()
            } else {
                val s = soundStreams[which]; val max = am.getStreamMaxVolume(s).coerceAtLeast(1); val cells = minOf(max, 10)
                am.setStreamVolume(s, Math.round(v * max / cells.toFloat()).coerceAtLeast(if (which == 3) 1 else 0), 0)
            }
            val label = arrayOf("RING", "MESSAGE", "MUSIC", "CALL")[which]
            if (which < 2) io.github.durkimat.phoneguard.keys.F2Service.showVolume(lv.pos(this, slot), lv.MAX, label) // the level being set, even while the ringer is off
            else io.github.durkimat.phoneguard.keys.F2Service.showStreamVolume(soundStreams[which], label)
            val id = if (slot == "") "chime" else tones.pick(this, slot).takeIf { it != "stock" } ?: if (which == 1) "pair" else "chime"
            val g = if (which < 2) gain * (if (which == 0) io.github.durkimat.phoneguard.alarm.ToneStore.RING_AMP else io.github.durkimat.phoneguard.alarm.ToneStore.MSG_AMP) / 0.6 else 1.0
            // quick presses: the running sample is cut at once and only the last level is played, after a short pause with no further press
            tones.stopSample(); ui.removeCallbacks(sampleRun)
            sampleRun = Runnable { Thread { tones.sample(this, usage, id, g) }.start() }
            ui.postDelayed(sampleRun, 120)
        } catch (e: Exception) { Log.log(this, "sound: volume ${e.javaClass.simpleName}"); model.notify("This phone would not change that") }
        refresh()
    }

    private var loop: io.github.durkimat.phoneguard.alarm.LoopPlayer? = null
    private var loopVol = 5
    private val loopOff = Runnable { previewStop() }

    /** The alarm tune on a loop at a volume step, so a level can be judged; a new step changes it at once, and it stops after a few seconds of nothing or when the form is left. */
    private var loopTone = ""
    private fun previewLoop(tone: String, vol: Int) {
        if (io.github.durkimat.phoneguard.alarm.RingState.sounding) return
        loopVol = vol
        if (loop != null && loopTone == tone) { ui.removeCallbacks(loopOff); ui.postDelayed(loopOff, 8_000); return } // same tune: only the level changes
        previewStop(); loopTone = tone
        try {
            val p = io.github.durkimat.phoneguard.alarm.LoopPlayer(this, io.github.durkimat.phoneguard.alarm.Tones.render(io.github.durkimat.phoneguard.alarm.Tones.byId(tone), amp = 0.85, style = io.github.durkimat.phoneguard.alarm.ToneStore.style(this)), { io.github.durkimat.phoneguard.alarm.AlarmGain.level(loopVol) })
            p.start(); loop = p
            ui.postDelayed(loopOff, 8_000)
        } catch (_: Exception) { }
    }
    private fun previewStop() { ui.removeCallbacks(loopOff); loop?.stop(); loop = null }

    /** Puts the saved alarms, timer and stopwatch into the model, and has it save what the person changes. */
    private fun loadClock() {
        val st = io.github.durkimat.phoneguard.alarm.AlarmStore
        model.alarms = st.alarms(this); model.clockPrefs = st.prefs(this); model.timer = st.timer(this); model.stopwatch = st.stopwatch(this)
        val cfg = io.github.durkimat.phoneguard.Store.config(this)
        model.alarmsAllowed = io.github.durkimat.phoneguard.core.Engine.alarms(cfg, io.github.durkimat.phoneguard.Clock.now())
        val auto = android.provider.Settings.Global.getInt(contentResolver, android.provider.Settings.Global.AUTO_TIME, 1) == 1
        model.timeSettable = cfg?.timeLocal == true || !auto
        model.tonePicks = mapOf("ring" to io.github.durkimat.phoneguard.alarm.ToneStore.pick(this, "ring"), "sms" to io.github.durkimat.phoneguard.alarm.ToneStore.pick(this, "sms"), "wa" to io.github.durkimat.phoneguard.alarm.ToneStore.pick(this, "wa"))
        model.toneStyle = io.github.durkimat.phoneguard.alarm.ToneStore.style(this).id
        model.onToneStyle = { id -> Thread {
            io.github.durkimat.phoneguard.alarm.ToneStore.setStyle(this, id)
            io.github.durkimat.phoneguard.alarm.ToneStore.preview("chime")
        }.start() }
        model.soundInfo = { soundInfo() }
        model.onRinger = { setRinger(it) }
        model.onVibrate = { kind, on -> io.github.durkimat.phoneguard.alarm.SoundLevels.setVibrates(this, if (kind == 0) io.github.durkimat.phoneguard.alarm.SoundLevels.RING else io.github.durkimat.phoneguard.alarm.SoundLevels.MSG, on); refresh() }
        model.onDo = { a -> perform(a) }
        model.onVolume = { which, v -> setVolume(which, v) }
        model.hasLightSensor = Brightness.hasSensor(this)
        model.adaptive = { Brightness.adaptive(this) }
        model.onAdaptive = { Brightness.setAdaptive(this, it); refresh() }
        model.brightness = { Brightness.read(this) }
        model.onBrightness = { Brightness.set(this, it); refresh() }
        val kept = createDeviceProtectedStorageContext().getSharedPreferences("kept", MODE_PRIVATE)
        model.drafts = kept.all.filterKeys { it.startsWith("draft_") }.map { it.key.removePrefix("draft_") to it.value.toString() }.toMap()
        model.onDraft = { key, text -> kept.edit().apply { if (text.isEmpty()) remove("draft_$key") else putString("draft_$key", text) }.apply() }
        loadSpeedDials()
        model.onSpeedDial = { d, number -> kept.edit().apply { if (number.isEmpty()) remove("speed_$d") else putString("speed_$d", number) }.apply() }
        LauncherData.onSendResult = { ok -> ui.post { model.notify(if (ok) "Message sent" else "Message not sent"); invalidate(D.CONVOS or D.INFO); refresh() } }
        model.onPreview = { io.github.durkimat.phoneguard.alarm.ToneStore.preview(it) }
        model.onTonePick = { slot, id -> Thread {
            val ok = io.github.durkimat.phoneguard.alarm.ToneStore.set(this, slot, id)
            if (slot == "wa") io.github.durkimat.phoneguard.notes.NoteService.instance?.applyWaTone()
            if (!ok && slot != "wa") ui.post { model.notify("This phone would not take that tune"); refresh() }
        }.start() }
        model.defaultAlarmVol = (cfg?.alarmVolume ?: 0).takeIf { it > 0 } ?: model.clockPrefs.volume
        model.onPreviewLoop = { tone, vol -> previewLoop(tone, vol) }
        model.onAlarmVolume = { vol -> io.github.durkimat.phoneguard.keys.F2Service.showVolume(vol, io.github.durkimat.phoneguard.alarm.AlarmMath.MAX_VOLUME, "ALARM") }
        model.onPreviewStop = { previewStop() }
        model.onAlarms = { st.saveAlarms(this, it) }
        model.onClockPrefs = { st.savePrefs(this, it) }
        model.onTimer = { st.saveTimer(this, it) }
        model.onStopwatch = { st.saveStopwatch(this, it) }
        model.onSetTime = { ms -> try { getSystemService(android.app.AlarmManager::class.java).setTime(ms); st.reschedule(this); true } catch (e: Exception) { Log.log(this, "set time: ${e.javaClass.simpleName}"); false } }
    }

    private fun refresh() {
        showMessagesNow()
        trackWhere()
        redraw()
        if (model.screen != loadedScreen) dirty.getAndUpdate { it or D.SCREEN }
        loadMessagePicture()
        if (model.screen == Screen.HOME) { ui.removeCallbacks(homeTick); ui.post(homeTick) }
        if (model.screen == Screen.MUSIC) { ui.removeCallbacks(musicTick); ui.postDelayed(musicTick, 1000) }
        if (model.screen == Screen.TIMER || model.screen == Screen.STOPWATCH) { ui.removeCallbacks(clockTick); ui.postDelayed(clockTick, 200) }
        load()
    }

    private class Loaded {
        var info: HomeInfo? = null; var weather: WeatherData? = null; var androidSettings = false; var notes: List<io.github.durkimat.phoneguard.notes.NoteItem> = emptyList()
        var spConfigured = false; var spSignedIn = false; var sleepLabel: String? = null; var spectrum = false
        var waSetupAvail = false; var waSetupActive = false; var waOfficial = false; var waSim = false; var waSimNumber = ""; var waLinked = false; var waEnabled = false; var waCode: String? = null
        var radioNames: List<String> = emptyList(); var radioMode = "any"; var localOn = true; var homeOn = true
        var playingProvider: Provider? = null; var provStatus: Map<Provider, Int> = emptyMap()
        var contacts: List<Contact>? = null; var calls: List<CallEntry>? = null; var convos: List<Convo>? = null
        var waStatus: String? = null; var waUnread = 0; var waConvos: List<Convo>? = null
        var all: List<MenuItem>? = null; var pinned: List<String> = emptyList()
        var music: io.github.durkimat.phoneguard.music.MusicInfo? = null; var musicApp = false
        var running: List<RunningApp>? = null; var battery: BatteryInfo? = null
    }

    private fun load() {
        if (loading) return
        if (isDestroyed || loader.isShutdown) return   // a queued ui.post can run after onDestroy (activity recreated, e.g. by the theme change at first boot)
        var bits = dirty.getAndSet(0)
        if (bits == 0) return
        if (bits and D.CONTACTS != 0) bits = bits or D.CALLS or D.CONVOS or D.WA // names come from the contacts
        if (bits and D.SCREEN != 0 && model.screen == Screen.INBOX) bits = bits or D.CONVOS // opening Messages or the call log reads them afresh
        if (bits and D.SCREEN != 0 && model.screen == Screen.CALLLOG) bits = bits or D.CALLS
        loading = true
        val screen = model.screen
        val provider = model.provider
        loadedScreen = screen
        val known = model.contacts
        val bitsNow = bits
        try { loader.execute {
            val r = Loaded()
            try {
                if (bitsNow and D.INFO != 0) {
                    r.weather = WeatherStore.current(this)
                    r.androidSettings = LauncherData.touchAllowed(this)
                    r.notes = io.github.durkimat.phoneguard.notes.Notes.all()
                    r.spConfigured = io.github.durkimat.phoneguard.music.Spotify.configured(this)
                    r.spSignedIn = io.github.durkimat.phoneguard.music.Spotify.signedIn(this)
                    r.sleepLabel = io.github.durkimat.phoneguard.music.SleepTimer.label()
                    r.spectrum = prefs().getBoolean("spectrum", false)
                    r.waLinked = WhatsApp.linked(this)
                    r.waEnabled = WhatsApp.policy(this) != "off" && !LauncherData.useRealWhatsApp(this)
                    r.waCode = WhatsApp.pairCode
                    r.waSetupActive = io.github.durkimat.phoneguard.whatsapp.SetupRunner.active(this)
                    r.waSetupAvail = r.waSetupActive || io.github.durkimat.phoneguard.whatsapp.SetupRunner.canStart(this)
                    r.waOfficial = try { packageManager.getApplicationInfo(LauncherData.WHATSAPP, 0); true } catch (_: Exception) { false }
                    r.waSim = Store.config(this)?.whatsapp?.setup == "sim"
                    r.waSimNumber = io.github.durkimat.phoneguard.whatsapp.SetupRunner.simNumber(this)
                    r.radioNames = io.github.durkimat.phoneguard.music.Radio.stations(this).map { it.name }
                    providerStates().let { (playing, status) -> r.playingProvider = playing; r.provStatus = status }
                    io.github.durkimat.phoneguard.core.Engine.effective(Store.config(this), Store.boost(this), io.github.durkimat.phoneguard.Clock.now()).let { r.radioMode = it.radio; r.localOn = it.localMusic != "off"; r.homeOn = it.homeMusic != "off" }
                    r.info = LauncherData.info(this).copy(nowPlaying = homeNowPlaying())
                    WeatherStore.refreshIfDue(this) { ui.post { invalidate(D.INFO) } }
                }
                if (bitsNow and D.APPS != 0) { r.all = LauncherData.items(this); r.pinned = Store.config(this)?.pinned ?: emptyList() }
                if (bitsNow and D.CONTACTS != 0) r.contacts = LauncherData.contacts(this)
                val people = r.contacts ?: known
                if (bitsNow and D.CALLS != 0) r.calls = LauncherData.calls(this, people)
                if (bitsNow and D.CONVOS != 0) r.convos = LauncherData.convos(this, people)
                if (bitsNow and D.WA != 0 && WhatsApp.linked(this)) {
                    r.waStatus = WhatsApp.status; r.waUnread = WhatsApp.store(this).unreadTotal(); r.waConvos = WhatsApp.convos(this, people)
                }
                if (bitsNow and D.SCREEN != 0) when (screen) {
                    Screen.MUSIC -> { r.music = nowPlaying(provider); r.musicApp = io.github.durkimat.phoneguard.music.MusicController.spotifyInstalled(this); r.spSignedIn = io.github.durkimat.phoneguard.music.Spotify.signedIn(this) }
                    Screen.MUSICMENU -> spotifyOrLocal() // looks again at Spotify, so the symbol next to it is right
                    Screen.RUNNING -> r.running = io.github.durkimat.phoneguard.IdleReaper.running(this)
                    Screen.BATTERY -> r.battery = LauncherData.batteryInfo(this)
                    else -> {}
                }
            } catch (e: Exception) { Log.log(this, "launcher data: ${e.javaClass.simpleName}") }
            ui.post { apply(r, bitsNow, screen); loading = false; if (dirty.get() != 0) load() }
        } } catch (_: java.util.concurrent.RejectedExecutionException) { loading = false }
    }

    private var homeMusicTick = false

    /** A short, plain reason for a PIN that could not be changed ("Not ready yet" and the like mean the phone could not use its device-owner token). */
    private fun lockWhy(r: String) = when (r) { "Not ready yet", "The phone refused the PIN", "Could not change the PIN", "Needs a Family phone" -> "Could not set the PIN. Ask your parent"; else -> r }

    /** Takes what the background read found into the model (main thread) and draws. */
    private fun apply(r: Loaded, bits: Int, screen: Screen) {
        model.openOpts = io.github.durkimat.phoneguard.Edition.openOptions(this)
        model.edition = io.github.durkimat.phoneguard.Edition.get(this).name.lowercase()
        val reading = model.screen == Screen.THREAD || model.screen == Screen.WRITE // not while reading or writing, so a message arriving cannot shift what is on the screen
        r.info?.let {
            if (it.nowPlaying != null && model.screen == Screen.HOME && !homeMusicTick) { homeMusicTick = true; ui.postDelayed({ homeMusicTick = false; if (model.screen == Screen.HOME) invalidate(D.INFO) }, 5_000) } // keeps the progress bar moving while the home screen is up
            model.weather = r.weather; model.androidSettings = r.androidSettings; model.notes = r.notes
            model.spConfigured = r.spConfigured; if (screen != Screen.MUSIC) model.spSignedIn = r.spSignedIn
            model.sleepLabel = r.sleepLabel ?: ""; model.spectrum = r.spectrum
            model.waLinked = r.waLinked; model.waEnabled = r.waEnabled
            model.waSetupAvail = r.waSetupAvail; model.waSetupActive = r.waSetupActive; model.waOfficial = r.waOfficial; model.waSim = r.waSim; model.waSimNumber = r.waSimNumber
            model.radioNames = r.radioNames; model.radioMode = r.radioMode; model.localOn = r.localOn; model.homeOn = r.homeOn
            model.playingProvider = r.playingProvider; model.provStatus = r.provStatus
            model.waCode = if (model.screen == Screen.WAPAIR && r.waLinked) null else r.waCode
            model.badges = it.badges; model.musicOn = it.musicOn; model.setNowPages(listOfNotNull("music".takeIf { _ -> it.nowPlaying != null }, "event".takeIf { _ -> it.nextEvents.isNotEmpty() })); model.dataView = it.dataView; model.plainWall = it.plainWall; model.wifiShown = it.wifi >= 0; model.btShown = it.bt >= 0; model.dataShown = it.data >= 0
            model.connWifi = it.wifi; model.connBt = it.bt; model.connData = it.data; model.batteryPct = it.batteryPct; model.noSim = it.signalBars < 0
            lastInfo = it; ui.removeCallbacks(homeTick); if (it.timerEndAt > 0) ui.post(homeTick)
        }
        r.all?.let { all ->
            model.apps = LauncherData.otherApps(all, r.pinned)
            model.extraItems = LauncherData.settingsExtras(all)
            model.extrasMenu = LauncherData.extrasMenu(all, r.pinned, androidApps = model.androidSettings)
            model.setItems(LauncherData.menu(all, r.pinned, androidApps = model.androidSettings))
        }
        r.contacts?.let { model.contacts = it }
        r.calls?.let { if (model.screen != Screen.CALLLOG) model.calls = it else dirty.getAndUpdate { d -> d or D.CALLS } }
        r.convos?.let { if (!reading) model.convos = it else dirty.getAndUpdate { d -> d or D.CONVOS } }
        if (bits and D.WA != 0) {
            if (r.waLinked || model.waLinked) { r.waStatus?.let { model.waStatus = it }; model.waUnread = r.waUnread }
            r.waConvos?.let { model.refreshOpenChat(it) } // deletions, edits and fetched media show even while reading
            r.waConvos?.let { if (!reading) model.waConvos = it else dirty.getAndUpdate { d -> d or D.WA } }
        }
        if (model.screen == screen) {
            r.music?.let { model.music = it; model.musicApp = r.musicApp; model.spSignedIn = r.spSignedIn }
            r.running?.let { model.running = it }
            r.battery?.let { model.battery = it }
        }
        model.radioIndex = io.github.durkimat.phoneguard.music.Radio.state.index
        redraw()
    }

    private val radioChanged: () -> Unit = { invalidate(D.SCREEN or D.INFO) }
    private val sms = object : android.database.ContentObserver(ui) { override fun onChange(selfChange: Boolean) { invalidate(D.CONVOS or D.INFO) } }
    private val callLog = object : android.database.ContentObserver(ui) { override fun onChange(selfChange: Boolean) { invalidate(D.CALLS or D.INFO) } }
    /** A new, changed or deleted event: the Now strip's event page follows within a second or so (a sync writes many rows, so it waits for the burst to settle). */
    private val calRefresh = Runnable { invalidate(D.INFO) }
    private val calObs = object : android.database.ContentObserver(ui) { override fun onChange(selfChange: Boolean) { LauncherData.invalidateNext(); ui.removeCallbacks(calRefresh); ui.postDelayed(calRefresh, 800) } }
    private val contactsObs = object : android.database.ContentObserver(ui) { override fun onChange(selfChange: Boolean) { invalidate(D.CONTACTS or D.INFO) } }

    private fun key(code: Int): Pair<Key, Int>? = KeyMap.of(code)

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.action == android.view.MotionEvent.ACTION_DOWN) io.github.durkimat.phoneguard.notes.ScreenWake.touched(this)
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        if (ev.action == android.view.KeyEvent.ACTION_DOWN && announced != null) announcementSeen()
        // the side button of the J36 sends F2 (from the pmic key input, next to power): two quick presses open the camera, unless a call is on or the mode has no camera
        if (ev.keyCode == KeyEvent.KEYCODE_F2) {
            // the same gesture machine as the accessibility service (this only runs when the service is off): one press camera, two torch
            if (io.github.durkimat.phoneguard.camera.CameraActivity.isFront()) return true
            val now = android.os.SystemClock.uptimeMillis()
            when (ev.action) {
                KeyEvent.ACTION_DOWN -> if (ev.repeatCount == 0) { io.github.durkimat.phoneguard.keys.Proximity.watch(this); f2Do(f2.down(now, io.github.durkimat.phoneguard.keys.F2Actions.policy(this))); f2Schedule() }
                KeyEvent.ACTION_UP -> { f2Do(f2.up(now, io.github.durkimat.phoneguard.keys.F2Actions.policy(this))); f2Schedule() }
            }
            return true
        }
        val k = key(ev.keyCode) ?: return super.dispatchKeyEvent(ev)
        if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) skin.finishMotion()
        // a 0 still waiting to see whether it is a hold goes in as soon as another key is pressed, so that fast dialling never loses it or swaps the order
        if (zeroWaiting && ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0 && !(k.first == Key.DIGIT && k.second == 0)) {
            zeroWaiting = false; ui.removeCallbacks(keysHelpHold); helpFired = true
            perform(model.onKey(Key.DIGIT, 0))
        }
        // a key UP acts only if its DOWN came on the screen that is showing now (see DownGate): Back is handled on DOWN, so its UP lands on the next screen
        val upOk = when {
            ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0 -> { downGate.down(ev.keyCode, model.screen); true }
            ev.action == KeyEvent.ACTION_UP -> downGate.up(ev.keyCode, model.screen)
            else -> true
        }
        if (ev.action == KeyEvent.ACTION_UP && k.first == Key.SOFT_RIGHT) ui.removeCallbacks(homeRightHold) // a hold that was armed on another screen must not fire later
        if (model.screen == Screen.WRITE && (model.writeButton == WriteButton.MIC || model.voiceState != 0) && voiceKey(k.first, ev)) return true
        // Now playing: a long press of OK is a real Stop (the music is stopped and dropped, the app closed); a short press is play/pause when the key comes up
        if (model.screen == Screen.MUSIC && model.music.active && k.first == Key.OK) {
            when (ev.action) {
                KeyEvent.ACTION_DOWN -> if (ev.repeatCount == 0) { musicStopFired = false; ui.removeCallbacks(musicStopHold); ui.postDelayed(musicStopHold, 800) }
                KeyEvent.ACTION_UP -> { ui.removeCallbacks(musicStopHold); if (!musicStopFired && upOk) perform(model.onKey(k.first, k.second)); musicStopFired = false }
            }
            return true
        }
        // Now playing: a tap on left or right (or 4 and 6) skips the track when the key comes up; holding it winds back or forward instead
        if (model.screen == Screen.MUSIC && model.music.active && model.provider != Provider.RADIO && (k.first == Key.LEFT || k.first == Key.RIGHT || (k.first == Key.DIGIT && (k.second == 4 || k.second == 6)))) {
            val dir = if (k.first == Key.RIGHT || k.second == 6) 1 else -1
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) { seekDir = dir; seekFired = false; seekSteps = 0; ui.removeCallbacks(seekStep); ui.postDelayed(seekStep, 500) }
            else if (ev.action == KeyEvent.ACTION_UP) { ui.removeCallbacks(seekStep); if (!seekFired && upOk) perform(if (dir > 0) Action.MusicNext else Action.MusicPrevious); seekFired = false }
            return true
        }
        // radio Now playing: a short press of 1 to 9 plays that preset; holding it stores the playing station there (where the mode allows any station)
        if (model.screen == Screen.MUSIC && model.music.active && model.provider == Provider.RADIO && model.radioMode == "any" && k.first == Key.DIGIT && k.second in 1..9) {
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) { presetDigit = k.second; presetStored = false; presetDown = true; ui.removeCallbacks(storePreset); ui.postDelayed(storePreset, 400) }
            else if (ev.action == KeyEvent.ACTION_UP && presetDown) { presetDown = false; ui.removeCallbacks(storePreset); if (!presetStored) perform(model.onKey(k.first, k.second)); presetStored = false }
            return true
        }
        // holding 0 shows what the keys do here; a short press is an ordinary 0, acted on when the key comes up
        if (k.first == Key.DIGIT && k.second == 0 && model.keysHelpOnHold) {
            when (ev.action) {
                KeyEvent.ACTION_DOWN -> if (ev.repeatCount == 0) { helpFired = false; zeroWaiting = true; ui.removeCallbacks(keysHelpHold); ui.postDelayed(keysHelpHold, android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
                KeyEvent.ACTION_UP -> { ui.removeCallbacks(keysHelpHold); zeroWaiting = false; if (!helpFired && upOk) perform(model.onKey(k.first, k.second)); helpFired = false }
            }
            return true
        }
        // Home with nothing chosen: the right soft key is Contacts on a short press (acted on when the key comes up) and Music on a long one
        if (k.first == Key.SOFT_RIGHT && model.screen == Screen.HOME && model.homeFocus < 0) {
            when (ev.action) {
                KeyEvent.ACTION_DOWN -> if (ev.repeatCount == 0) { homeRightFired = false; ui.removeCallbacks(homeRightHold); ui.postDelayed(homeRightHold, android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
                KeyEvent.ACTION_UP -> { ui.removeCallbacks(homeRightHold); if (!homeRightFired && upOk) perform(model.onKey(k.first, k.second)); homeRightFired = false }
            }
            return true
        }
        // a number held on the home screen rings its speed dial (1: voicemail); the digit is typed at once, as ever
        if (k.first == Key.DIGIT && k.second in 1..9) {
            if (ev.action == KeyEvent.ACTION_UP) ui.removeCallbacks(speedHold)
            else if (ev.repeatCount == 0 && model.screen == Screen.HOME) { speedDigit = k.second; ui.removeCallbacks(speedHold); ui.postDelayed(speedHold, android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
        }
        if (k.first == Key.SOFT_RIGHT || k.first == Key.RIGHT) {
            if (ev.action == KeyEvent.ACTION_UP) ui.removeCallbacks(holdDelete)
            else if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0 && k.first == Key.SOFT_RIGHT) { ui.removeCallbacks(holdDelete); ui.postDelayed(holdDelete, android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
        }
        if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
            val before = model.screen
            val was = model.provider
            val a = model.onKey(k.first, k.second)
            if (model.provider != was) pauseSource(was) // a different music source was chosen: the old one stops, so only one thing is ever playing
            // moving the highlight up or down in a list changes nothing that needs reading again (contacts, messages, apps, music...): redraw at once from what is held
            val info = lastInfo
            if (a == Action.Redraw && (k.first == Key.UP || k.first == Key.DOWN || (model.layout == Layout.GRID && (k.first == Key.LEFT || k.first == Key.RIGHT))) && model.screen == before && before in moveOnly && info != null) skin.render(model, info)
            else perform(a)
        }
        else if (ev.action == KeyEvent.ACTION_UP) perform(model.onRelease(k.first, k.second))
        return true // consume the key up as well so Back never leaves the launcher
    }

    private var speedDigit = 0
    private val speedHold = Runnable { perform(model.heldDigit(speedDigit)) }
    private var helpFired = false
    private var zeroWaiting = false
    private val keysHelpHold = Runnable { if (zeroWaiting && model.keysHelpOnHold) { zeroWaiting = false; helpFired = true; perform(model.openKeysHelp()) } }
    private var musicStopFired = false
    private val musicStopHold = Runnable { if (model.screen != Screen.MUSIC) return@Runnable; musicStopFired = true; perform(model.stopMusic(model.provider)) }

    private val downGate = DownGate()

    private var homeRightFired = false
    private val homeRightHold = Runnable {
        if (model.screen != Screen.HOME) return@Runnable
        homeRightFired = true
        perform(model.openMusicFromHome())
    }

    /** Lists where a press of Up or Down only moves the highlight, so no data needs reloading. */
    private val moveOnly = setOf(Screen.MENU, Screen.SETTINGS, Screen.CONTACTS, Screen.CALLLOG, Screen.INBOX, Screen.APPS, Screen.GAMES, Screen.WHATSAPP, Screen.MUSICMENU, Screen.PLAYLISTS, Screen.DEVICES, Screen.SEARCHRES, Screen.WIFI, Screen.BT, Screen.THEME, Screen.FONT, Screen.LOOK, Screen.SOUNDSET, Screen.THISPHONE, Screen.RUNNING, Screen.NOTES, Screen.RADIO, Screen.RADIOMENU, Screen.SPOTIFYMENU, Screen.RADIOBROWSE, Screen.RADIORES, Screen.CONNECTIONS)

    /** The delete key held on a text: after the long-press delay a word goes at a time, again every [WordDelete.REPEAT_MS] until the key is let go (or nothing is left). */
    private val holdDelete: Runnable = object : Runnable {
        override fun run() {
            if (model.onHoldDelete()) { saveBest(); refresh(); ui.postDelayed(this, WordDelete.REPEAT_MS) }
        }
    }

    private var presetDigit = 0
    private var presetStored = false
    private var presetDown = false
    private val storePreset = Runnable { presetStored = true; perform(Action.RadioStore(presetDigit)) }

    private var seekDir = 0
    private var seekFired = false
    private var seekSteps = 0
    /** While left or right is held on Now playing: every second the song moves 10 s (30 s after five steps) until the key is let go. */
    private val seekStep: Runnable = object : Runnable {
        override fun run() {
            if (model.screen != Screen.MUSIC || !model.music.active) return
            seekFired = true; seekSteps++
            val m = model.music
            val step = if (seekSteps > 5) 30_000L else 10_000L
            val limit = if (m.durationMs > 0) m.durationMs - 1000 else Long.MAX_VALUE
            val target = (m.positionMs + seekDir * step).coerceIn(0L, limit.coerceAtLeast(0))
            seekHold = target to System.currentTimeMillis()
            model.music = m.copy(positionMs = target); lastInfo?.let { skin.render(model, it) }
            if (model.provider == Provider.LOCAL) io.github.durkimat.phoneguard.music.LocalMusic.seek(target)
            else spOrLocal({ sp.seek(this@LauncherActivity, target) }, { io.github.durkimat.phoneguard.music.MusicController.seekTo(this@LauncherActivity, target) })
            ui.postDelayed(this, 1000)
        }
    }
    /** Where the last wind went and when: for a few seconds the position is taken from here, because Spotify still reports the old place for a moment. */
    private var seekHold: Pair<Long, Long>? = null

    private fun perform(a: Action) {
        when (a) {
            Action.None -> {}
            Action.Redraw -> { saveBest(); refresh() }
            is Action.PairWa -> Thread {
                if (io.github.durkimat.phoneguard.companion.WorkerLink.isPaired(this)) ui.post { model.notify("Checking settings..."); refresh() }
                val r = WhatsApp.pair(this, a.number)
                ui.post { if (r.startsWith("error")) model.notify("Could not start: " + r.removePrefix("error: ").take(40)); invalidate(D.WA or D.INFO); refresh() }
            }.start()
            is Action.SaveNameStyle -> { prefs().edit().putString("wa_names", a.id).apply(); refresh() }
            Action.ResyncWa -> Thread {
                val r = WhatsApp.resync(this)
                ui.post { model.notify(if (r.startsWith("error")) "Re-sync failed: " + r.removePrefix("error: ").take(28) else "Re-synced"); invalidate(D.WA or D.INFO); refresh() }
            }.start()
            Action.UnlinkWa -> Thread {
                val r = WhatsApp.logout(this)
                ui.post { model.notify(if (r.startsWith("error")) "Could not unlink: " + r.removePrefix("error: ").take(30) else "Unlinked"); invalidate(D.WA or D.INFO); refresh() }
            }.start()
            Action.SetupStart -> Thread {
                val ok = io.github.durkimat.phoneguard.whatsapp.SetupRunner.start(this)
                ui.post { model.notify(if (ok) "Setup started" else "Setup is not allowed now"); invalidate(D.WA or D.INFO); refresh() }
            }.start()
            Action.UninstallOfficial -> Thread {
                io.github.durkimat.phoneguard.AppInstaller.removeOfficialWhatsApp(this)
                ui.post { model.notify("WhatsApp removed"); invalidate(D.WA or D.INFO); refresh() }
            }.start()
            Action.SetupEnd -> Thread { io.github.durkimat.phoneguard.whatsapp.SetupRunner.end(this); ui.post { model.notify("Setup finished"); invalidate(D.WA or D.INFO); refresh() } }.start()
            Action.SetupOpenOfficial -> {
                try { startActivity(packageManager.getLaunchIntentForPackage(LauncherData.WHATSAPP)?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { model.notify("Could not open WhatsApp") }
                refresh()
            }
            Action.PickWallpaper -> if (io.github.durkimat.phoneguard.launcher.LauncherData.cameraAllowed(this)) start(io.github.durkimat.phoneguard.gallery.GalleryActivity.pickWallpaper(this)) else { model.notify("Photos are off in this mode"); refresh() }
            is Action.WaViewMedia -> start(io.github.durkimat.phoneguard.gallery.GalleryActivity.messageMedia(this, a))
            is Action.WaGetMedia -> {
                model.waFetching = model.waFetching + a.mid; refresh()
                Thread {
                    val why = WhatsApp.fetchMedia(this, a.chat, a.mid)
                    ui.post { model.waFetching = model.waFetching - a.mid; if (why.isNotEmpty()) model.notify(why); invalidate(D.WA); refresh() }
                }.start()
            }
            Action.AboutLoad -> { ui.removeCallbacks(aboutTick); ui.post(aboutTick); refresh() }
            Action.CheckNow -> { refresh(); checkNow() }
            is Action.EmojiUsed -> { io.github.durkimat.phoneguard.picker.PickerActivity.rememberEmoji(this, a.id); redraw() }
            Action.PickSticker -> openPicker(io.github.durkimat.phoneguard.picker.PickKind.STICKER)
            Action.WaOpen -> { WhatsApp.touch(this); invalidate(D.WA or D.INFO); refresh() }
            is Action.WaRead -> { WhatsApp.readChat(this, a.chat); WhatsApp.store(this).markRead(a.chat); invalidate(D.WA or D.INFO); refresh() }
            is Action.SendWa -> Thread {
                val r = WhatsApp.sendNow(this, a.chat, a.body)
                if (r == "sent") io.github.durkimat.phoneguard.whatsapp.LearnedStore.learn(this, a.body, ::knownWord)
                ui.post { if (r != "sent") model.notify("Not sent: $r"); invalidate(D.WA or D.INFO); refresh() }
            }.start()
            Action.ChooseOpen -> Thread { io.github.durkimat.phoneguard.Edition.chooseOpen(this); ui.post { refresh() } }.start()
            is Action.SetTimeZone -> Thread { val ok = Regional.applyZone(this, a.id); ui.post { model.notify(if (ok) "Time zone set" else "Could not set the time zone"); refresh() } }.start()
            is Action.SetLockPin -> Thread { val r = io.github.durkimat.phoneguard.ScreenLock.childSet(this, a.current, a.pin); ui.post { if (r.isEmpty()) model.notify("PIN saved") else model.lockFailed(lockWhy(r)); lockPush(); refresh() } }.start()
            is Action.RemoveLockPin -> Thread { val r = io.github.durkimat.phoneguard.ScreenLock.childRemove(this, a.current); ui.post { if (r.isEmpty()) model.notify("PIN removed") else model.lockFailed(lockWhy(r)); lockPush(); refresh() } }.start()
            Action.ConfirmLockForParent -> io.github.durkimat.phoneguard.ScreenLock.confirmIntent(this)?.let { start(it) } ?: ui.post { model.notify("No PIN to confirm"); refresh() }
            Action.LockLoad -> { lockPush(); refresh() }
            Action.OpenAndroidLock -> start(Intent(android.app.admin.DevicePolicyManager.ACTION_SET_NEW_PASSWORD))
            Action.DataLoad -> Thread {
                val plan = io.github.durkimat.phoneguard.net.DataUsage.plan(this); val sims = io.github.durkimat.phoneguard.net.DataUsage.sims(this)
                val android = io.github.durkimat.phoneguard.net.DataUsage.fromAndroid(this)
                val v = io.github.durkimat.phoneguard.net.DataUsage.view(this); val until = io.github.durkimat.phoneguard.net.DataUsage.renewal(this)
                ui.post { model.dataPlan = plan; model.dataFromAndroid = android; model.dataSims = sims; model.dataView = v; model.dataRenews = if (until > 0) java.text.SimpleDateFormat("d MMM", java.util.Locale.UK).format(java.util.Date(until)) else ""; refresh() }
            }.start()
            is Action.SaveDataPlan -> Thread { io.github.durkimat.phoneguard.net.DataUsage.save(this, a.plan); ui.post { invalidate(D.INFO); refresh(); perform(Action.DataLoad) } }.start()
            is Action.SetLanguage -> Thread { val ok = Regional.applyLanguage(this, a.tag); ui.post { model.notify(if (ok) "Language set" else "Could not set the language"); refresh() } }.start()
            Action.StartFamily -> start(Intent(this, io.github.durkimat.phoneguard.companion.EnrolActivity::class.java))
            Action.EraseAndRestart -> io.github.durkimat.phoneguard.Edition.eraseAndRestart(this)
            is Action.SaveOpenOption -> { io.github.durkimat.phoneguard.Edition.setOpenOption(this, a.key, a.value); io.github.durkimat.phoneguard.Controller.evaluateAsync(this, "open option"); refresh() }
            is Action.SaveSpeaker -> { prefs().edit().putBoolean("speaker", a.shown).apply(); refresh() }
            is Action.SavePredictive -> { prefs().edit().putBoolean("predictive", a.on).apply(); refresh() }
            is Action.SaveOption -> {
                prefs().edit().also { if (a.id.isEmpty()) it.remove("opt_" + a.key) else it.putString("opt_" + a.key, a.id) }.apply()
                applyLook(); heldNote(a.key); refresh()
            }
            is Action.SavePreset -> {
                Presets.byId(a.id)?.let { pr ->
                    prefs().edit().putString("theme", pr.theme).putString("menu_style", pr.menuStyle).also { e -> Choices.keys.forEach { k -> pr.style[k]?.let { e.putString("opt_$k", it) } ?: e.remove("opt_$k") } }.apply()
                    applyLook(); if (lockedLook.isNotEmpty()) model.notify("Set by a parent")
                    val shown = model.theme; Thread { LockWallpaper.apply(this, shown) }.start()
                }
                refresh()
            }
            is Action.SaveFont -> { prefs().edit().putString("font", a.id).apply(); applyLook(); heldNote("font"); refresh() }
            is Action.SaveMenuStyle -> { prefs().edit().putString("menu_style", a.id).apply(); applyLook(); heldNote("menu_style"); refresh() }
            is Action.SaveTheme -> { if (Themes.byId(a.id).skin == "calm") { keepGuard(calmGuard().chosenAgain()); calmStarted = false }; prefs().edit().putString("theme", a.id).apply(); applyLook(); heldNote("theme"); val shown = model.theme; Thread { LockWallpaper.apply(this, shown) }.start(); refresh() }
            is Action.OpenNote -> {
                val n = io.github.durkimat.phoneguard.notes.Notes.all().firstOrNull { it.key == a.key }
                val text = n?.pkg == LauncherData.MESSAGES
                if (!text) try { n?.intent?.send() } catch (e: Exception) { Log.log(this, "open note: ${e.javaClass.simpleName}") }
                io.github.durkimat.phoneguard.notes.NoteService.instance?.clearKey(a.key)
                if (text) model.openInbox() else model.noteOpened() // the other app comes to the front; Back from it retraces to the list
                refresh()
            }
            is Action.SmsRead -> { Thread { LauncherData.markSmsSeen(this, a.address); ui.post { invalidate(D.INFO or D.CONVOS or D.SCREEN); refresh() } }.start() }
            is Action.DeleteMessages -> { Thread { LauncherData.deleteMessages(this, a.id, a.msgs, a.all); ui.post { invalidate(D.INFO or D.CONVOS or D.SCREEN); refresh() } }.start(); refresh() }
            is Action.DeleteCalls -> { Thread { val ok = LauncherData.deleteCalls(this, a.call); ui.post { if (!ok) model.notify("Could not delete"); invalidate(D.INFO or D.CALLS or D.SCREEN); refresh() } }.start(); refresh() }
            is Action.ClearNote -> { io.github.durkimat.phoneguard.notes.NoteService.instance?.clearKey(a.key); refresh() }
            Action.ClearNotes -> { io.github.durkimat.phoneguard.notes.NoteService.instance?.clearEverything(); refresh() }
            is Action.RadioLoad -> Thread {
                val rb = io.github.durkimat.phoneguard.music.RadioBrowser
                val l = when (a.kind) { "top" -> rb.top(a.arg); "tag" -> rb.byTag(a.arg); else -> rb.byCountry(a.arg) }
                ui.post { model.radioRes = l ?: emptyList(); model.radioStatus = if (l == null) "Could not load" else "Nothing found"; refresh() }
            }.start()
            is Action.RadioSearch -> Thread {
                val l = io.github.durkimat.phoneguard.music.RadioBrowser.search(a.query)
                ui.post { model.radioRes = l ?: emptyList(); model.radioStatus = if (l == null) "Could not search" else "Nothing found"; refresh() }
            }.start()
            is Action.RadioPlayUrl -> { model.provider = Provider.RADIO; io.github.durkimat.phoneguard.music.Radio.playUrl(this, a.name, a.url); model.music = model.music.copy(active = true, source = "radio", playing = true, buffering = true); invalidate(D.SCREEN); refresh() }
            is Action.RadioFav -> { val added = io.github.durkimat.phoneguard.music.RadioFavs.toggle(this, a.name, a.url); model.notify(if (added) "Added to presets" else "Removed from presets"); invalidate(D.INFO); refresh() }
            is Action.RadioStore -> io.github.durkimat.phoneguard.music.Radio.state.let { st ->
                if (st.url.isNotEmpty()) { io.github.durkimat.phoneguard.music.RadioFavs.setSlot(this, a.slot, st.station, st.url); io.github.durkimat.phoneguard.music.Radio.reindex(this); model.notify("Saved as preset ${a.slot}"); invalidate(D.INFO or D.SCREEN); refresh() }
            }
            Action.RadioFavCurrent -> io.github.durkimat.phoneguard.music.Radio.state.let { st ->
                if (st.url.isNotEmpty()) {
                    if (!io.github.durkimat.phoneguard.music.RadioFavs.has(this, st.url) && io.github.durkimat.phoneguard.music.Radio.stations(this).any { it.url == st.url }) model.notify("Already in the list")
                    else { val added = io.github.durkimat.phoneguard.music.RadioFavs.toggle(this, st.station, st.url); model.notify(if (added) "Added to the list" else "Removed from the list"); invalidate(D.INFO or D.SCREEN) }
                    refresh()
                }
            }
            is Action.RadioPlay -> { model.provider = Provider.RADIO; io.github.durkimat.phoneguard.music.Radio.play(this, a.index); model.music = model.music.copy(active = true, source = "radio", playing = true, buffering = true); invalidate(D.SCREEN); refresh() }
            Action.LocalLoad -> { redraw(); loadLibrary() }
            is Action.LocalPlay -> { model.provider = Provider.LOCAL; io.github.durkimat.phoneguard.music.LocalMusic.play(this, a.songs, a.index, a.from, a.shuffle); model.music = localInfo() ?: model.music; invalidate(D.SCREEN); refresh() }
            is Action.LocalDelete -> deleteSong(a.track.id)
            Action.UsbTransfer -> usbTransfer()
            Action.HomeServers -> { model.homeCopied(io.github.durkimat.phoneguard.music.HomeLibrary.progress.takeIf { io.github.durkimat.phoneguard.music.HomeLibrary.copying }.orEmpty(), io.github.durkimat.phoneguard.music.HomeLibrary.copying); redraw(); Thread { val found = io.github.durkimat.phoneguard.music.HomeLibrary.servers(this); ui.post { model.homeFound(found); redraw() } }.start() }
            is Action.HomeFolder -> { redraw(); Thread { val items = io.github.durkimat.phoneguard.music.HomeLibrary.folder(this, a.server, a.id); ui.post { model.homeRead(a.server, a.id, items); redraw() } }.start() }
            is Action.HomeCopy -> { io.github.durkimat.phoneguard.music.HomeLibrary.copy(this, a.server, a.item, homeCopyChanged); homeCopyChanged(); redraw() }
            Action.HomeStopCopy -> io.github.durkimat.phoneguard.music.HomeLibrary.stopCopy()
            Action.LocalShuffle -> io.github.durkimat.phoneguard.music.LocalMusic.toggleShuffle()
            Action.LocalRepeat -> io.github.durkimat.phoneguard.music.LocalMusic.cycleRepeat()
            is Action.MusicStop -> {
                if (a.provider == Provider.RADIO) io.github.durkimat.phoneguard.music.MusicStop.radio(this) else if (a.provider == Provider.LOCAL) io.github.durkimat.phoneguard.music.MusicStop.local(this) else io.github.durkimat.phoneguard.music.MusicStop.spotify(this, "by hand")
                invalidate(D.INFO); refresh()
            }
            Action.MusicPlayPause -> if (model.provider == Provider.LOCAL) { model.music = model.music.copy(playing = !io.github.durkimat.phoneguard.music.LocalMusic.playing); redraw(); io.github.durkimat.phoneguard.music.LocalMusic.toggle(this) } else if (model.provider == Provider.RADIO) { val on = io.github.durkimat.phoneguard.music.Radio.playing; model.music = model.music.copy(playing = !on, buffering = false); redraw(); io.github.durkimat.phoneguard.music.Radio.toggle(this) } else {
                val was = model.music.playing
                playHold = !was to System.currentTimeMillis() + 5000
                model.music = model.music.copy(playing = !was); lastInfo?.let { skin.render(model, it) } // show it at once; the player confirms in a moment
                spOrLocal({ if (was) sp.pause(this) else sp.resume(this) }, { io.github.durkimat.phoneguard.music.MusicController.playPause(this) })
            }
            Action.MusicNext -> if (model.provider == Provider.LOCAL) io.github.durkimat.phoneguard.music.LocalMusic.next() else if (model.provider == Provider.RADIO) io.github.durkimat.phoneguard.music.Radio.next(this) else spOrLocal({ sp.next(this) }, { io.github.durkimat.phoneguard.music.MusicController.next(this) })
            Action.MusicPrevious -> if (model.provider == Provider.LOCAL) io.github.durkimat.phoneguard.music.LocalMusic.previous() else if (model.provider == Provider.RADIO) io.github.durkimat.phoneguard.music.Radio.previous(this) else spOrLocal({ sp.previous(this) }, { io.github.durkimat.phoneguard.music.MusicController.previous(this) })
            is Action.MusicVolume -> {
                // on another device the volume is Spotify's for that device; on this phone it is the phone's music volume
                if (sp.signedIn(this) && !model.music.thisPhone) {
                    // the same step and bar as the side keys, for the device Spotify is playing on
                    val pct = (model.music.volumePct + (if (a.up) 10 else -10)).coerceIn(0, 100)
                    val name = model.music.device.uppercase().take(8)
                    model.music = model.music.copy(volumePct = pct)
                    if (!io.github.durkimat.phoneguard.keys.F2Service.showVolume(pct, 100, name)) model.notify("Volume $pct%")
                    Thread { sp.volume(this, pct); spPolledAt = 0; ui.post { invalidate(D.SCREEN); refresh() } }.start()
                    redraw()
                } else { io.github.durkimat.phoneguard.music.MusicController.volume(this, a.up); model.music = model.music.copy(volumePct = io.github.durkimat.phoneguard.music.MusicController.volumePct(this))
                    if (!io.github.durkimat.phoneguard.keys.F2Service.showStreamVolume(android.media.AudioManager.STREAM_MUSIC, "MUSIC")) model.notify("Volume ${model.music.volumePct}%") // without the service that draws the bar, say it in words
                    lastInfo?.let { skin.render(model, it) } } // a light redraw: the full refresh reloads messages and calls and made the analyser stutter
            }
            is Action.SoundTest -> io.github.durkimat.phoneguard.SoundTest.play(this, a.route)
            Action.SpShuffle -> Thread { sp.shuffle(this, !model.music.shuffle); spPolledAt = 0; ui.postDelayed({ invalidate(D.SCREEN); refresh() }, 500) }.start()
            Action.SpRepeat -> Thread { sp.repeat(this, when (model.music.repeat) { "off" -> "context"; "context" -> "track"; else -> "off" }); spPolledAt = 0; ui.postDelayed({ invalidate(D.SCREEN); refresh() }, 500) }.start()
            Action.DataToggle -> Thread { io.github.durkimat.phoneguard.net.RadioManager.userSet(this, "data", model.connData == 2); ui.postDelayed({ invalidate(D.INFO) }, 800) }.start()
            Action.WifiLoad -> { netNotice(""); startNetTick() }
            Action.WifiToggle -> Thread { val on = !model.wifiOn; io.github.durkimat.phoneguard.net.WifiControl.setEnabled(this, on); Thread.sleep(1200); loadNet() }.start()
            is Action.WifiConnect -> Thread { val ok = io.github.durkimat.phoneguard.net.WifiControl.connect(this, a.id); netNotice(if (ok) "Connecting..." else "Could not connect"); Thread.sleep(2500); loadNet() }.start()
            is Action.WifiForget -> Thread { val ok = io.github.durkimat.phoneguard.net.WifiControl.forget(this, a.id); netNotice(if (ok) "Forgotten" else "Could not forget"); Thread.sleep(500); loadNet() }.start()
            is Action.WifiJoin -> Thread { val ok = io.github.durkimat.phoneguard.net.WifiControl.join(this, a.ssid, a.password, a.caps, a.id); netNotice(if (ok) "Joining..." else "Could not join"); Thread.sleep(3000); loadNet() }.start()
            Action.BtLoad -> { netNotice(""); startNetTick() }
            Action.BtSearch -> Thread { io.github.durkimat.phoneguard.net.BluetoothControl.search(this); netNotice("Searching..."); loadNet() }.start()
            Action.BtToggle -> Thread { val m = io.github.durkimat.phoneguard.net.BluetoothControl.setEnabled(this, !model.btOn); if (m.isNotEmpty()) netNotice(m); Thread.sleep(1500); loadNet() }.start()
            is Action.BtPair -> Thread { io.github.durkimat.phoneguard.keys.F2Service.cover(true, "Pairing..."); val ok = io.github.durkimat.phoneguard.net.BluetoothControl.pair(this, a.address); if (!ok) io.github.durkimat.phoneguard.keys.F2Service.cover(false); netNotice(if (ok) "Pairing..." else "Could not pair"); Thread.sleep(3000); loadNet() }.start()
            is Action.BtConnect -> Thread {
                netNotice(if (a.connect) "Connecting..." else "Disconnecting...")
                val why = io.github.durkimat.phoneguard.net.BluetoothControl.connectAndVerify(this, a.address, a.connect)
                netNotice(why ?: (if (a.connect) "Connected" else "Disconnected")); loadNet()
            }.start()
            is Action.BtForget -> Thread { val ok = io.github.durkimat.phoneguard.net.BluetoothControl.forget(this, a.address); netNotice(if (ok) "Forgotten" else "Android refused"); Thread.sleep(500); loadNet() }.start()
            is Action.KillApp -> Thread { io.github.durkimat.phoneguard.IdleReaper.stop(this, a.pkg); ui.postDelayed({ invalidate(D.SCREEN); refresh() }, 300) }.start()
            Action.SpectrumToggle -> { val on = !model.spectrum; model.spectrum = on; prefs().edit().putBoolean("spectrum", on).apply(); refresh() }
            Action.SleepStep -> { io.github.durkimat.phoneguard.music.SleepTimer.step(this); refresh() }
            Action.SpSignIn -> start(sp.signInIntent(this))
            Action.SpSignOut -> { sp.signOut(this); spPlayer = null; model.spSignedIn = false; model.music = io.github.durkimat.phoneguard.music.MusicController.info(this); invalidate(D.INFO); refresh() }
            is Action.SpLoad -> Thread {
                if (a.kind == "playlists") {
                    val mem = io.github.durkimat.phoneguard.music.PlaylistMemory; val off = io.github.durkimat.phoneguard.music.PlaylistOffline
                    val pins = mem.pins(this); val played = mem.played(this); val rec = mem.offline(this)
                    fun show(list: List<io.github.durkimat.phoneguard.music.SpItem>, offlineOnly: Boolean) { model.spPins = pins; model.spPlayed = played; model.spOffline = rec; model.spOfflineOnly = offlineOnly; model.setPlaylists(list) }
                    val l = sp.playlists(this) { first -> ui.post { show(first, false); refresh() } }
                    // no internet: the downloaded playlists from the phone's own record, played through Spotify's own offline playback
                    if (l == null && rec.isNotEmpty()) ui.post { show(off.offlineList(rec), true); refresh() }
                    else ui.post { show(l ?: model.spRaw, false); model.spStatus = if (l == null) "Could not load" else "No playlists"; refresh() }
                }
                else {
                    var l = sp.devices(this)
                    if (l != null && l.none { thisPhone(it) }) l = wakeSpotify(l) // this phone only shows once Spotify is running on it
                    ui.post { model.spIsThisPhone = { d -> thisPhone(d) }; model.spDevices = (l ?: emptyList()).sortedByDescending { thisPhone(it) }; model.spStatus = if (l == null) "Could not load" else "No devices: open Spotify on this phone"; refresh() }
                }
            }.start()
            is Action.SpSearch -> Thread { val l = sp.search(this, a.query); ui.post { model.spResults = l ?: emptyList(); model.spStatus = if (l == null) "Could not search" else "Nothing found"; refresh() } }.start()
            Action.DataByApp -> Thread {
                val rows = io.github.durkimat.phoneguard.core.DataByApp.rows(io.github.durkimat.phoneguard.net.DataUsage.byApp(this))
                ui.post { model.setDataApps(rows); refresh() }
            }.start()
            is Action.WhereSearch -> Thread {
                val o = io.github.durkimat.phoneguard.where.WhereOrigin.get(this, 4_000)
                val body = org.json.JSONObject().put("q", a.query).also { j -> if (o != null) j.put("near", org.json.JSONObject().put("lat", o.lat).put("lon", o.lon).also { n -> if (o.lastKnown) n.put("lastKnown", true) }) }.toString()
                val r = io.github.durkimat.phoneguard.companion.WorkerLink.geo(this, "search", body)
                ui.post {
                    if (r == null) model.setWherePlaces(emptyList(), io.github.durkimat.phoneguard.voice.VoiceReply.NO_NETWORK)
                    else if (r.first == 200) {
                        val ans = io.github.durkimat.phoneguard.where.Where.parseAnswer(r.second)
                        if (ans.error == "need_position") model.askWhereTown(a.query)
                        else model.setWherePlaces(ans.places, "No places found", if (ans.category != null && o != null && o.lastKnown) (if (o.label == "home") "near home" else "from last known position") else "")
                    }
                    else model.setWherePlaces(emptyList(), io.github.durkimat.phoneguard.where.WhereReply.search(r.first))
                    refresh()
                }
            }.start()
            is Action.WhereTown -> Thread {
                // the child named a town: find it (an ordinary name search), then look for the kind of place around it
                fun call(body: org.json.JSONObject) = io.github.durkimat.phoneguard.companion.WorkerLink.geo(this, "search", body.toString())
                val t = call(org.json.JSONObject().put("q", a.town))
                val town = if (t != null && t.first == 200) io.github.durkimat.phoneguard.where.Where.parsePlaces(t.second).firstOrNull() else null
                val r = if (town == null) null else call(org.json.JSONObject().put("q", a.query).put("near", org.json.JSONObject().put("lat", town.lat).put("lon", town.lon)))
                ui.post {
                    when {
                        t == null -> model.setWherePlaces(emptyList(), io.github.durkimat.phoneguard.voice.VoiceReply.NO_NETWORK)
                        t.first != 200 -> model.setWherePlaces(emptyList(), io.github.durkimat.phoneguard.where.WhereReply.search(t.first))
                        town == null -> model.setWherePlaces(emptyList(), "Can't find that town")
                        r == null -> model.setWherePlaces(emptyList(), io.github.durkimat.phoneguard.voice.VoiceReply.NO_NETWORK)
                        r.first != 200 -> model.setWherePlaces(emptyList(), io.github.durkimat.phoneguard.where.WhereReply.search(r.first))
                        else -> model.setWherePlaces(io.github.durkimat.phoneguard.where.Where.parseAnswer(r.second).places, "No places found", "near ${town.name}")
                    }
                    refresh()
                }
            }.start()
            is Action.WhereRoute -> Thread {
                io.github.durkimat.phoneguard.whatsapp.LearnedStore.learn(this, "${a.to.name} ${a.to.area}", ::knownWord) // place names then predict when typed
                io.github.durkimat.phoneguard.where.RecentPlaces.remember(this, a.to)
                val o = io.github.durkimat.phoneguard.where.WhereOrigin.get(this, 12_000)
                if (o == null) { ui.post { model.setWherePlan(null, "", "I don't know where you are"); refresh() }; return@Thread }
                val body = org.json.JSONObject().put("from", org.json.JSONObject().put("lat", o.lat).put("lon", o.lon)).put("to", org.json.JSONObject().put("lat", a.to.lat).put("lon", a.to.lon)).also { j -> a.time?.let { j.put("time", it) } }.toString()
                val r = io.github.durkimat.phoneguard.companion.WorkerLink.geo(this, "route", body)
                ui.post {
                    if (r == null) model.setWherePlan(null, o.label, io.github.durkimat.phoneguard.voice.VoiceReply.NO_NETWORK)
                    else if (r.first == 200) model.setWherePlan(io.github.durkimat.phoneguard.where.Where.parsePlan(r.second), o.label, "No way found")
                    else model.setWherePlan(null, o.label, io.github.durkimat.phoneguard.where.WhereReply.message(r.first))
                    refresh()
                }
            }.start()
            is Action.SpPin -> { val m = io.github.durkimat.phoneguard.music.PlaylistMemory; m.setPins(this, model.spPins); refresh() }
            is Action.SpOffline -> Thread { offlineJob(a) }.start()
            is Action.SpPlay -> Thread { io.github.durkimat.phoneguard.music.PlaylistMemory.markPlayed(this, a.uri); io.github.durkimat.phoneguard.music.Radio.release(this); io.github.durkimat.phoneguard.music.LocalMusic.release(this); if (model.spOfflineOnly) playOffline(a.uri) else playOnTarget(a.uri); pollAfterPlay() }.start()
            is Action.SpTransfer -> Thread { io.github.durkimat.phoneguard.music.Radio.release(this); io.github.durkimat.phoneguard.music.LocalMusic.release(this); sp.transfer(this, a.id); getSharedPreferences("music", MODE_PRIVATE).edit().putString("target", a.id).apply(); spPolledAt = 0; ui.postDelayed({ invalidate(D.SCREEN); refresh() }, 800) }.start()

            Action.OpenCamera -> start(Intent(this, io.github.durkimat.phoneguard.camera.CameraActivity::class.java))
            Action.OpenGallery -> start(Intent(this, io.github.durkimat.phoneguard.gallery.GalleryActivity::class.java))
            is Action.Launch -> launch(a.pkg)
            is Action.PlaceCall -> placeCall(a.number)
            // "Call" on a contact or in the call log opens our own dial screen with the number typed; one more press rings
            is Action.Call -> { model.startDial(a.number); refresh() }
            is Action.Send -> {
                val r = LauncherData.sendSms(this, a.to, a.body)
                if (r != LauncherData.SENDING) model.putBack(a.to, a.body)
                if (r == LauncherData.SENDING) io.github.durkimat.phoneguard.whatsapp.LearnedStore.learn(this, a.body, ::knownWord)
                model.notify(r); invalidate(D.CONVOS or D.INFO); refresh()
            }
            is Action.MailSync -> mailSync(a.force)
            is Action.Resend -> {
                LauncherData.deleteMessages(this, a.group.ifEmpty { a.to }, listOf(a.msg), false)
                val words = if (a.photo.isEmpty()) a.msg.body else io.github.durkimat.media.Rich.caption(a.msg).trim()
                if (a.group.isEmpty() && a.photo.isEmpty()) sent(LauncherData.sendSms(this, a.to, words)) else sendMms(a.members, a.group, words, a.photo)
            }
            is Action.SendMms -> sendMms(a.to, a.group, a.body, a.photo)
            Action.PickPhoto -> { io.github.durkimat.phoneguard.gallery.GalleryActivity.picked = null; start(io.github.durkimat.phoneguard.gallery.GalleryActivity.pickPhoto(this)) }
            Action.Voicemail -> try { getSystemService(android.telecom.TelecomManager::class.java).placeCall(Uri.fromParts("voicemail", "", null), null) } catch (e: Exception) { Log.log(this, "voicemail: ${e.javaClass.simpleName}"); model.notify("No voicemail"); refresh() }
            is Action.MailFetch -> Thread { val t = io.github.durkimat.phoneguard.mail.Mail.body(this, a.sent, a.uid); ui.post { model.setMailBody(a.uid, t); mailPush(); refresh() } }.start()
            is Action.MailSend -> Thread {
                val e = io.github.durkimat.phoneguard.mail.Mail.send(this, a.to, a.subject, a.body)
                ui.post { model.notify(if (e.isEmpty()) "Message sent" else "Not sent: " + e.take(30)); if (e.isEmpty()) mailSync(true) else refresh() }
            }.start()
            is Action.MailSeen -> Thread { io.github.durkimat.phoneguard.mail.Mail.setSeen(this, a.uid, a.seen); ui.post { mailPush(); refresh() } }.start()
            is Action.MailDelete -> Thread { val e = io.github.durkimat.phoneguard.mail.Mail.delete(this, a.sent, a.uid); ui.post { if (e.isNotEmpty()) model.notify("Not deleted: " + e.take(24)); mailPush(); refresh() } }.start()
            is Action.MailSetup -> Thread {
                val e = io.github.durkimat.phoneguard.mail.Mail.setup(this, a.account, a.password)
                ui.post { model.mailStatus = ""; mailPush(); model.notify(if (e.isEmpty()) "Signed in" else e.take(60)); if (e.isEmpty()) mailSync(true) else refresh() }
            }.start()
            Action.MailRemove -> { io.github.durkimat.phoneguard.mail.Mail.remove(this); mailPush(); refresh() }
            is Action.CalLoad -> Thread {
                val ev = calendar.events(a.from, a.to)
                var cals = calendar.calendars().filter { it.writable }
                if (cals.isEmpty() && checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED) { calendar.ensureWritable(); cals = calendar.calendars().filter { it.writable } }
                ui.post { model.calEvents = ev; model.calWritable = cals; refresh() }
            }.start()
            is Action.CalSave -> Thread { try { calendar.save(a.event) } catch (e: Exception) { ui.post { model.notify("Not saved") } }; calReload() }.start()
            is Action.ContactSave -> Thread { if (a.id == 0L) io.github.durkimat.phoneguard.ContactStore.add(this, a.name, a.numbers) else io.github.durkimat.phoneguard.ContactStore.update(this, a.id, a.name, a.numbers); ui.post { invalidate(D.CONTACTS or D.INFO); refresh() } }.start()
            is Action.ContactDelete -> Thread { io.github.durkimat.phoneguard.ContactStore.delete(this, a.id); ui.post { invalidate(D.CONTACTS or D.INFO); refresh() } }.start()
            is Action.CalDelete -> Thread { try { calendar.delete(a.id) } catch (_: Exception) { }; calReload() }.start()
            Action.ForgetWords -> { io.github.durkimat.phoneguard.whatsapp.LearnedStore.forget(this); model.notify("Forgotten"); refresh() }
            Action.CallKey -> { model.startDial(""); refresh() } // the green key anywhere in our screens: our dial pad, never the stock dialler
            else -> {} // the call actions belong to the call screen
        }
    }

    private var mailBusy = false
    /** Puts what the phone has kept of the mail (small files) into the model. */
    private fun mailPush() {
        val m = io.github.durkimat.phoneguard.mail.Mail
        model.mailConfig = m.account(this); model.mailInbox = m.inbox(this); model.mailSent = m.sent(this)
    }
    /** Shows the kept mail at once, then checks the server if it has been a while (or [force]) and nothing else is checking. */
    /** How often this mode checks email by itself, in minutes (0 or less: only when asked). */
    private fun mailEveryMin(): Int = io.github.durkimat.phoneguard.core.SyncPlan.mail(io.github.durkimat.phoneguard.core.Engine.effective(io.github.durkimat.phoneguard.Store.config(this), io.github.durkimat.phoneguard.Store.boost(this), io.github.durkimat.phoneguard.Clock.now()).sync)

    private fun mailSync(force: Boolean, everyMin: Int = 15) {
        mailPush()
        val m = io.github.durkimat.phoneguard.mail.Mail
        if (m.account(this) == null || mailBusy || (!force && (everyMin <= 0 || !m.stale(this, everyMin * 60_000L)))) { refresh(); return }
        mailBusy = true; model.mailStatus = "Checking..."; refresh()
        Thread {
            val e = m.sync(this)
            ui.post { mailBusy = false; mailPush(); model.mailStatus = e; if (force) model.notify(if (e.isEmpty()) "Mail checked" else e.take(40)); refresh() }
        }.start()
    }

    /** Reads the calendar again for the window the model last asked for, and redraws. */
    private fun calReload() {
        val (from, to) = model.calRange
        val ev = calendar.events(from, to)
        ui.post { model.calEvents = ev; refresh() }
    }

    /** The other device the side keys are changing (Now playing is open and the music is elsewhere): its volume and short name. */
    private fun remoteVolumeNow(): Pair<Int, String>? {
        val m = model.music
        if (model.screen != Screen.MUSIC || !sp.signedIn(this) || !m.active || m.thisPhone) return null
        return m.volumePct to m.device.uppercase().take(8)
    }

    private fun remoteVolumeStep(up: Boolean): Pair<Int, String>? {
        if (remoteVolumeNow() == null) return null
        val m = model.music
        val pct = (m.volumePct + (if (up) 10 else -10)).coerceIn(0, 100)
        model.music = m.copy(volumePct = pct)
        Thread { sp.volume(this, pct); spPolledAt = 0 }.start()
        return pct to m.device.uppercase().take(8)
    }

    /** Pauses a music source that is playing (the radio lets go of its stream, Spotify is told to pause); does nothing if it is not playing. */
    private fun pauseSource(p: Provider) {
        if (p == Provider.LOCAL) { io.github.durkimat.phoneguard.music.LocalMusic.pause(this); return }
        if (p == Provider.RADIO) { if (io.github.durkimat.phoneguard.music.Radio.playing) io.github.durkimat.phoneguard.music.Radio.stop(this); return }
        if (providerStates().second[Provider.SPOTIFY] != 2) return
        spOrLocal({ sp.pause(this) }, { io.github.durkimat.phoneguard.music.MusicController.playPause(this) })
    }

    private fun spOrLocal(api: () -> Unit, local: () -> Unit) {
        if (sp.signedIn(this) && spPlayer != null) Thread { api(); spPolledAt = 0; ui.postDelayed({ invalidate(D.SCREEN); refresh() }, 600) }.start()
        else { local(); ui.postDelayed({ invalidate(D.SCREEN); refresh() }, 500) }
    }

    /** Start a playlist, album or song on the chosen device: the one picked in "Play on" if it is still there, else this phone, else wherever it is playing. */
    /** A spoken command from the side button: do it the way a person would, through our own screens and rules. */
    private fun voiceAction(json: String) {
        val say = { t: String -> model.notify(t); invalidate(D.SCREEN); refresh() }
        when (val cmd = io.github.durkimat.phoneguard.voice.VoiceCommand.parse(json)) {
            is io.github.durkimat.phoneguard.voice.VoiceCommand.Call -> Thread {
                val all = LauncherData.contacts(this)
                val i = io.github.durkimat.phoneguard.voice.NameMatch.best(all.map { it.name }, cmd.name)
                ui.post { if (i == null) say("No contact called ${cmd.name}") else { model.startDial(all[i].numbers.first()); say("Call ${all[i].name}? Press the call key") } }
            }.start()
            is io.github.durkimat.phoneguard.voice.VoiceCommand.Timer -> if (cmd.minutes == 0) { perform(model.openTimer()); refresh() } else {
                // our own timer (the Clock app's), started now; it rings through the same ring screen
                val t = io.github.durkimat.phoneguard.alarm.TimerState(length = cmd.minutes * 60).start(io.github.durkimat.phoneguard.Clock.now())
                io.github.durkimat.phoneguard.alarm.AlarmStore.saveTimer(this, t); model.timer = t
                say("Timer set for ${cmd.minutes} min")
            }
            is io.github.durkimat.phoneguard.voice.VoiceCommand.Play -> {
                if (!LauncherData.musicShown(this) || !model.spSignedIn) say("Music is not available here") else Thread { voicePlay(cmd) }.start()
            }
            is io.github.durkimat.phoneguard.voice.VoiceCommand.Navigate -> if (!LauncherData.whereShown(this)) say("Navigate is not available here") else perform(model.searchWhere(cmd.destination))
            is io.github.durkimat.phoneguard.voice.VoiceCommand.Unknown -> say(cmd.say)
        }
    }

    /** Plays the playlist, artist or song that was asked for: the child's own playlists first, then a Spotify search. "Spotify" alone resumes. */
    private fun voicePlay(cmd: io.github.durkimat.phoneguard.voice.VoiceCommand.Play) {
        val say = { t: String -> ui.post { model.notify(t); invalidate(D.SCREEN); refresh() } }
        if (cmd.query.equals("spotify", true)) { sp.resume(this); say("Playing"); return }
        var pick: io.github.durkimat.phoneguard.music.SpItem? = null
        if (cmd.kind == "playlist" || cmd.kind == "any") {
            val mine = sp.playlists(this).orEmpty()
            io.github.durkimat.phoneguard.voice.NameMatch.best(mine.map { it.label }, cmd.query)?.let { pick = mine[it] }
        }
        if (pick == null) {
            val found = sp.search(this, cmd.query).orEmpty()
            val want = when (cmd.kind) { "playlist" -> "spotify:playlist:"; "artist" -> "spotify:artist:"; "song" -> "spotify:track:"; else -> "" }
            pick = found.firstOrNull { it.uri.startsWith(want) }
        }
        val p = pick
        if (p == null) { say("Couldn't find ${cmd.query}"); return }
        ui.post { perform(Action.SpPlay(p.uri)); model.notify("Playing ${p.label.substringAfter(": ")}"); refresh() }
    }

    // ---- voice typing: hold OK on the microphone button, speak, let go ----
    private var voiceCap: io.github.durkimat.phoneguard.voice.VoiceCapture? = null
    private var voiceStart: Runnable? = null
    private var voiceCancelled = false
    private fun voiceAllowed() = LauncherData.voiceTypingAllowed(this)

    private fun voiceRedraw() { invalidate(D.SCREEN); refresh() }
    private fun voiceNotice(text: String) { model.notify(text); voiceRedraw() }

    /** The keys while the microphone button has the focus or a recording is going. Returns true when the key was dealt with here. */
    private fun voiceKey(k: Key, ev: KeyEvent): Boolean {
        val down = ev.action == KeyEvent.ACTION_DOWN
        if (model.voiceState == 2) return true // sending: keys wait
        if (model.voiceState == 1) {
            if (k == Key.OK && ev.action == KeyEvent.ACTION_UP) { voiceCap?.stop() }
            else if (down && ev.repeatCount == 0 && (k == Key.SOFT_RIGHT || k == Key.END)) { voiceCancelled = true; voiceCap?.cancel(); model.voiceState = 0; voiceRedraw() }
            return true
        }
        if (k != Key.OK) return false
        if (down) { if (ev.repeatCount == 0) { val r = Runnable { voiceStart = null; startVoice() }; voiceStart = r; ui.postDelayed(r, 250) }; return true }
        if (ev.action == KeyEvent.ACTION_UP) { val r = voiceStart; if (r != null) { ui.removeCallbacks(r); voiceStart = null; perform(model.onKey(Key.OK, -1)) } }
        return true
    }

    private fun startVoice() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val online = try { cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true } catch (_: Exception) { false }
        if (!online) { voiceNotice(io.github.durkimat.phoneguard.voice.VoiceReply.NO_NETWORK); return }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) { voiceNotice("Microphone is off"); return }
        try { getSystemService(android.os.Vibrator::class.java)?.vibrate(android.os.VibrationEffect.createOneShot(40, android.os.VibrationEffect.DEFAULT_AMPLITUDE)) } catch (_: Exception) { }
        voiceCancelled = false; model.voiceState = 1; model.voiceLevel = 0
        val cap = io.github.durkimat.phoneguard.voice.VoiceCapture(io.github.durkimat.phoneguard.voice.VoiceWav.MAX_DICTATION_MS,
            { lv -> ui.post { if (model.voiceState == 1) { model.voiceLevel = lv; voiceRedraw() } } }, { pcm -> ui.post { finishVoice(pcm) } })
        voiceCap = cap; cap.start(); voiceRedraw()
    }

    private fun finishVoice(pcm: ByteArray?) {
        voiceCap = null
        if (voiceCancelled) { model.voiceState = 0; voiceRedraw(); return }
        if (pcm == null) { model.voiceState = 0; voiceNotice("Microphone not available"); return }
        if (io.github.durkimat.phoneguard.voice.VoiceWav.millis(pcm.size) < io.github.durkimat.phoneguard.voice.VoiceWav.MIN_MS) { model.voiceState = 0; voiceNotice("Hold OK and speak"); return }
        model.voiceState = 2; voiceRedraw()
        val wav = io.github.durkimat.phoneguard.voice.VoiceWav.wav(pcm)
        Thread {
            val r = io.github.durkimat.phoneguard.companion.WorkerLink.voiceTranscribe(this, wav, "dictation")
            ui.post {
                model.voiceState = 0
                when (r) {
                    is io.github.durkimat.phoneguard.voice.VoiceReply.Heard -> { model.voiceInsert(r.text); if (r.low) model.notify("Check the words") }
                    io.github.durkimat.phoneguard.voice.VoiceReply.Nothing -> model.notify(io.github.durkimat.phoneguard.voice.VoiceReply.DIDNT_CATCH)
                    is io.github.durkimat.phoneguard.voice.VoiceReply.Refused -> model.notify(r.shown)
                    is io.github.durkimat.phoneguard.voice.VoiceReply.Failed -> model.notify(r.shown)
                }
                voiceRedraw()
            }
        }.start()
    }


    /** The `#` key: download the playlist for offline listening, or remove the download. Runs on a worker thread; the outcome is a notice on the Playlists screen. */
    private fun offlineJob(a: Action.SpOffline) {
        val mem = io.github.durkimat.phoneguard.music.PlaylistMemory; val off = io.github.durkimat.phoneguard.music.PlaylistOffline
        val why = io.github.durkimat.phoneguard.music.PlaylistJob.whyNot(this, a.remove)
        if (why != null) { ui.post { model.notify(why); refresh() }; return }
        if (!a.remove) ui.post { model.spBusy = model.spBusy + a.uri; model.setPlaylists(if (model.spOfflineOnly) off.offlineList(model.spOffline) else model.spRaw); refresh() }
        val r = io.github.durkimat.phoneguard.music.PlaylistJob.run(this, a.uri, a.remove)
        // what the playlist's own button said corrects the phone's record, since Spotify never tells us later
        val nowOffline: Boolean? = when {
            r.ok -> !a.remove
            r.firstSeen == io.github.durkimat.phoneguard.core.PlaylistDrive.State.OFFLINE -> true
            r.firstSeen == io.github.durkimat.phoneguard.core.PlaylistDrive.State.NOT_OFFLINE -> false
            else -> null
        }
        var pins = mem.pins(this); var rec = mem.offline(this)
        if (nowOffline == true && a.uri !in rec) off.downloaded(pins, rec, a.uri, a.name, System.currentTimeMillis()).let { pins = it.first; rec = it.second }
        if (nowOffline == false && a.uri in rec) off.removed(pins, rec, a.uri).let { pins = it.first; rec = it.second }
        mem.setPins(this, pins); mem.setOffline(this, rec)
        ui.post {
            model.spPins = pins; model.spOffline = rec; model.spBusy = model.spBusy - a.uri
            model.setPlaylists(if (model.spOfflineOnly) off.offlineList(rec) else model.spRaw)
            model.notify(if (r.ok) (if (a.remove) "Download removed" else "Downloaded") else r.detail.replaceFirstChar { it.uppercase() })
            refresh()
        }
    }

    /** Spotify's own offline playback of a downloaded playlist (no internet, so not the Web API player). */
    private fun playOffline(uri: String) {
        val id = io.github.durkimat.phoneguard.music.PlaylistOffline.idOf(uri) ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("spotify:playlist:$id:play")).setPackage("com.spotify.music").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Log.log(this, "spotify offline play: sent spotify:playlist:$id:play")
            // Spotify came to the front: bring our Now Playing screen back after a moment
            Thread.sleep(1500)
            ui.post { start(Intent(this, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)); spPolledAt = 0; refresh() }
            ui.postDelayed({ spPolledAt = 0; invalidate(D.SCREEN); refresh() }, 4_000)
        } catch (e: Exception) {
            Log.log(this, "spotify offline play: ${e.javaClass.simpleName}")
            val why = if (e is android.content.ActivityNotFoundException) "Spotify is not installed" else "Could not start Spotify"
            ui.postDelayed({ model.notify(why); refresh() }, 1000) // after the Now Playing redraw, so the notice is not wiped
        }
    }

    /** Spotify takes a moment to report a new track, so look again a few times after a play (each look is drawn as soon as it answers). */
    private fun pollAfterPlay() { for (ms in longArrayOf(800, 2000, 3500, 5500)) ui.postDelayed({ spPolledAt = 0; invalidate(D.SCREEN); refresh() }, ms) }

    private fun playOnTarget(uri: String) {
        val pickedId = getSharedPreferences("music", MODE_PRIVATE).getString("target", null)
        val downloaded = uri in model.spOffline
        val devices = sp.devices(this)
        // a downloaded playlist plays through Spotify's own offline playback when its Web API cannot be reached
        if (devices == null && downloaded) { Log.log(this, "spotify play: Web API unreachable, playing the download offline"); playOffline(uri); return }
        var list = devices ?: emptyList()
        var target = list.firstOrNull { it.id == pickedId } ?: list.firstOrNull { thisPhone(it) }
        if (target == null && !io.github.durkimat.phoneguard.music.MusicController.spotifyInstalled(this)) {
            Log.log(this, "spotify play: the Spotify app is not installed on this phone")
            ui.post { model.notify("Spotify is not installed on this phone"); refresh() }
            if (list.none { it.active }) return
            target = list.firstOrNull { it.active }
        }
        if (target == null) {
            list = wakeSpotify(list)
            target = list.firstOrNull { thisPhone(it) } ?: list.firstOrNull { it.active }
        }
        Log.log(this, "spotify play: devices=[" + list.joinToString { it.name + "/" + it.type + (if (it.active) "*" else "") } + "] target=" + (target?.name ?: "none"))
        val code = sp.play(this, uri, target?.id)
        if (downloaded && (target == null || code !in 200..299)) { Log.log(this, "spotify play: Web API play gave $code, playing the download offline"); playOffline(uri) }
    }

    /**
     * This phone is not on Spotify's device list until Spotify is running here, and Spotify cannot be started invisibly (it refuses
     * other apps' service connections). Open it, bring our screens back after a second, then wait up to 9 s for the phone to appear.
     * Returns the newest device list.
     */
    private fun wakeSpotify(before: List<io.github.durkimat.phoneguard.music.SpDevice>): List<io.github.durkimat.phoneguard.music.SpDevice> {
        var list = before
        if (!io.github.durkimat.phoneguard.music.MusicController.spotifyInstalled(this)) return list
        val covered = io.github.durkimat.phoneguard.keys.F2Service.cover(true)
        if (covered) Thread.sleep(250) else ui.post { model.notify("Starting Spotify..."); refresh() }
        launch(io.github.durkimat.phoneguard.music.MusicController.SPOTIFY_PKG)
        Thread.sleep(1200)
        ui.post { start(Intent(this, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        var waited = 0
        var found = false
        while (waited < 9000 && !found) {
            Thread.sleep(1000); waited += 1000
            list = sp.devices(this) ?: emptyList()
            found = list.any { thisPhone(it) }
        }
        io.github.durkimat.phoneguard.keys.F2Service.cover(false)
        Log.log(this, "spotify cold start: " + (if (found) "phone listed after ${waited / 1000}s" else "phone did not appear"))
        return list
    }

    private fun placeCall(number: String) {
        // *# and six digits is an unlock code, not a number to ring: it never goes to the network
        when (val r = io.github.durkimat.phoneguard.Unlock.enter(this, number)) {
            io.github.durkimat.phoneguard.Unlock.Result.NotACode, io.github.durkimat.phoneguard.Unlock.Result.Off -> {}
            is io.github.durkimat.phoneguard.Unlock.Result.Done -> { model.clearDial(); model.goHome(); model.notify("Unlocked for ${r.minutes} min"); refresh(); return }
            is io.github.durkimat.phoneguard.Unlock.Result.Locked -> { model.clearDial(); model.notify("Try again in ${r.minutes} min"); refresh(); return }
            io.github.durkimat.phoneguard.Unlock.Result.Wrong -> { model.clearDial(); model.notify("Code not accepted"); refresh(); return }
        }
        try {
            getSystemService(android.telecom.TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), null)
        } catch (e: Exception) {
            Log.log(this, "launcher: could not place call: ${e.javaClass.simpleName}")
            model.notify("Cannot call"); refresh()
        }
    }

    private fun launch(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return Log.log(this, "launcher: no launch intent for $pkg")
        start(i)
    }

    /** Tells the model what the screen lock looks like now (it is read from the system, so off the main thread). */
    private fun lockPush() {
        Thread {
            val set = io.github.durkimat.phoneguard.ScreenLock.isSet(this); val known = io.github.durkimat.phoneguard.ScreenLock.canVerify(this)
            val ready = io.github.durkimat.phoneguard.ScreenLock.tokenReady(this); val by = io.github.durkimat.phoneguard.ScreenLock.state(this).optString("by", "")
            val note = io.github.durkimat.phoneguard.ScreenLock.takeParentNote(this)
            ui.post { model.lockSet = set; model.lockKnown = known; model.lockParentReady = ready; model.lockBy = if (by == "null") "" else by; if (note) model.notify("Your parent changed your PIN"); refresh() }
        }.start()
    }

    private fun openPicker(kind: io.github.durkimat.phoneguard.picker.PickKind) {
        io.github.durkimat.phoneguard.picker.PickerResult.take() // nothing stale
        start(io.github.durkimat.phoneguard.picker.PickerActivity.intent(this, kind))
    }

    private fun sent(what: String) { model.notify(what); invalidate(D.CONVOS or D.INFO); refresh() }

    private fun sendMms(to: List<String>, group: String, words: String, photo: String) {
        model.notify(LauncherData.SENDING); refresh()
        Thread {
            val r = LauncherData.sendMms(this, to, group, words, photo)
            ui.post { if (r != LauncherData.SENDING) model.putBack(group.ifEmpty { to.first() }, words); sent(r) }
        }.start()
    }

    /** What a picker chose goes to the write screen it was opened from (if we are still on it: a mode change goes Home and drops it). */
    private fun takePicked() {
        io.github.durkimat.phoneguard.gallery.GalleryActivity.picked?.let { io.github.durkimat.phoneguard.gallery.GalleryActivity.picked = null; model.photoChosen(it); refresh() }
        val (kind, item) = io.github.durkimat.phoneguard.picker.PickerResult.take() ?: return
        if (kind != io.github.durkimat.phoneguard.picker.PickKind.STICKER) return
        val chat = model.stickerChosen() ?: return
        model.notify("Sending sticker...")
        Thread {
            val r = WhatsApp.sendSticker(this, chat, item.id)
            ui.post { model.notify(if (r == "sent") "Sticker sent" else "Not sent: $r"); invalidate(D.WA or D.INFO); refresh() }
        }.start()
    }

    // ---- About phone, and notices about updates

    private var checkingNow = false

    private fun aboutInfo(): AboutInfo {
        val version = io.github.durkimat.phoneguard.BuildConfig.VERSION_NAME
        val worker = io.github.durkimat.phoneguard.companion.WorkerLink.isPaired(this)
        val sys = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK).format(java.util.Date(android.os.Build.TIME)) + ", security " + android.os.Build.VERSION.SECURITY_PATCH
        val number = io.github.durkimat.phoneguard.OwnNumber.read(this)
        if (!worker && !io.github.durkimat.phoneguard.Link.isPaired(this)) return AboutInfo(version, canCheck = false, system = sys, number = number)
        val (at, failed) = if (worker) io.github.durkimat.phoneguard.companion.WorkerLink.lastCheck(this) else io.github.durkimat.phoneguard.Link.lastCheck(this)
        val last = if (at == 0L) "" else java.text.SimpleDateFormat(if (android.text.format.DateUtils.isToday(at)) "HH:mm" else "d MMM HH:mm", java.util.Locale.UK).format(java.util.Date(at)) +
            if (failed.isEmpty()) ", worked" else ", failed: " + io.github.durkimat.phoneguard.update.UpdateStatus.plainError(failed)
        val busy = io.github.durkimat.phoneguard.AppInstaller.status(this)?.takeIf { it.phase != io.github.durkimat.phoneguard.update.Phase.DONE && it.phase != io.github.durkimat.phoneguard.update.Phase.FAILED }?.words
            ?: io.github.durkimat.phoneguard.SystemUpdater.status(this)?.takeIf { it.state != "done" && it.state != "failed" }?.let { "A system update is being installed." }
        return AboutInfo(version, true, last, busy.orEmpty(), checkingNow, sys, number)
    }

    /** Keeps About phone up to date while it is on screen. */
    private val aboutTick: Runnable = object : Runnable {
        override fun run() {
            if (model.screen != Screen.ABOUT || !inFront) return
            model.showAbout(aboutInfo())
            lastInfo?.let { skin.render(model, it) }
            ui.postDelayed(this, 1_500)
        }
    }

    private fun checkNow() {
        checkingNow = true
        io.github.durkimat.phoneguard.SyncClock.runAll(this) // calendar, email and WhatsApp too
        val done = { _: String -> ui.post { checkingNow = false; ui.removeCallbacks(aboutTick); ui.post(aboutTick) }; Unit }
        if (io.github.durkimat.phoneguard.companion.WorkerLink.isPaired(this)) io.github.durkimat.phoneguard.companion.WorkerLink.checkNow(this, done)
        else io.github.durkimat.phoneguard.Link.checkNow(this, done)
    }

    /** The update notice on screen. It counts as read once it has had its full time there, or a key is pressed while it shows. */
    private var announced: String? = null

    /** Shows a waiting notice about an update, if the screen is on to be read. It goes after a few seconds or at a key press. */
    private fun showAnnouncementNow() {
        if (!getSystemService(android.os.PowerManager::class.java).isInteractive) return
        io.github.durkimat.phoneguard.AppInstaller.announcement(this)?.let { announced = it; model.notify(it); redraw(); refresh() }
    }

    private fun announcementSeen() { announced?.let { io.github.durkimat.phoneguard.AppInstaller.announcementRead(this, it); announced = null } }

    /** Puts the next waiting message from the parent's phone over the screen, when no other pop-up is up (one at a time, each until OK). */
    private fun showMessagesNow() {
        if (!model.canShowIncoming || !getSystemService(android.os.PowerManager::class.java).isInteractive) return
        io.github.durkimat.phoneguard.live.MessageBox.next()?.let { (title, body) -> model.showIncoming(title, body); redraw() }
    }

    /** A message page with a picture on the phone: have it ready to draw, and redraw when it is. */
    private fun loadMessagePicture() {
        val m = model.shownMsg?.takeIf { model.screen == Screen.THREAD && model.pictureOf(it) == io.github.durkimat.media.Rich.Picture.READY } ?: return
        val theme = Themes.byId(model.theme)
        io.github.durkimat.phoneguard.gallery.ChatPictures.ensure(this, m.mediaPath, m.kind == "video" || m.kind == "gif", theme.lcd, theme.ink) { ui.post { refresh() } }
    }

    private fun start(i: Intent): Boolean =
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { Log.log(this, "launcher: could not start ${i.action}: ${e.javaClass.simpleName}"); false }
}
