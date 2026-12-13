package io.github.durkimat.phoneguard

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import io.github.durkimat.phoneguard.core.Lockdown
import io.github.durkimat.phoneguard.launcher.LauncherActivity
import io.github.durkimat.phoneguard.launcher.LauncherData

/**
 * The School-style lockdown, one setting at a time. Each function takes the wanted state and makes the
 * phone match, so calling them again with the same answer changes nothing.
 */
object LockdownEnforcer {
    private val main = Handler(Looper.getMainLooper())

    fun apply(c: Context, ld: Lockdown, visible: Set<String>) {
        Pregrant.run(c, visible)
        HomeApp.apply(c, ld.launcher == "nokia")
        RotationLock.set(c, locked = ld.launcher == "nokia")
        LockScreenNotes.set(c, hidden = ld.launcher == "nokia")
        // heads-up banners are NoPopups.baseline's job (always off); nothing here may switch them back on
        // the phone's own status bar, shade and quick settings are off in every mode: our own top bar and Notifications screen replace them (the mode's "shade" setting no longer matters)
        Enforcer.setStatusBar(c, disabled = true)
        TouchBlocker.set(c, block = !ld.touch)
        // while the call screen is up the left key stays remapped for it, whatever the mode says (a periodic re-check must not undo that)
        // the Nokia screens use the left key as their own soft key in every mode, so it is only left to DumberOS where another home screen is in use
        HardKeys.menuKeyOverlay(c, allowed = false)
        // the kiosk allows what the launcher menu shows, nothing else (Settings is visible but must stay out of reach)
        Kiosk.apply(c, ld.kiosk, LauncherData.items(c).map { it.pkg }.toSet())
    }

    /** Put everything back: used on release and by the debug reset. */
    fun releaseAll(c: Context) {
        TouchBlocker.set(c, false)
        Kiosk.apply(c, false, emptySet())
        Enforcer.setStatusBar(c, disabled = false)
        HardKeys.menuKeyOverlay(c, allowed = true)
        try { Dpm.dpm(c).clearPackagePersistentPreferredActivities(Dpm.admin(c), c.packageName) } catch (_: Exception) { }
        HomeApp.apply(c, false)
        RotationLock.set(c, false)
        LocationLock.set(c, false)
        LockScreenNotes.set(c, false)
        NoPopups.release(c)
    }
}

/**
 * DumberOS opens its own "notifications and quick settings" window from the Menu key (the left key
 * under the screen), whatever the status bar says. That key's action is a standard LineageOS button
 * setting, so while the shade is meant to be off we set it to "Nothing" and put the original back
 * afterwards. The write permission is a normal one, granted at install.
 */
object HardKeys {
    private val uri = android.net.Uri.parse("content://lineagesettings/system")
    private val keys = listOf("key_menu_action", "key_menu_long_press_action")

    private fun read(c: Context, name: String): String? = try {
        c.contentResolver.query(uri, arrayOf("value"), "name=?", arrayOf(name), null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) { null }

    /**
     * Only ever insert. Deleting (or updating by selection) makes the provider notify the whole table, and
     * DumberOS's InputSettingsObserver then throws a NullPointerException that takes down system_server.
     * An absent setting is restored by writing the platform default instead.
     */
    private val defaults = mapOf("key_menu_action" to "1", "key_menu_long_press_action" to "0")

    private fun write(c: Context, name: String, value: String?) {
        // a left key that does nothing is never what anyone wants back: treat "nothing" as the default
        val v = if (name == "key_menu_action" && value == "0") null else value
        c.contentResolver.insert(uri, android.content.ContentValues().apply { put("name", name); put("value", v ?: defaults[name] ?: "0") })
    }

    fun menuKeyOverlay(c: Context, allowed: Boolean) {
        try {
            val saved = Store.menuKeySaved(c)
            if (!allowed) {
                if (saved == null) {
                    val snap = org.json.JSONObject()
                    keys.forEach { snap.put(it, read(c, it) ?: org.json.JSONObject.NULL) }
                    Store.setMenuKeySaved(c, snap.toString())
                }
                // press: "voice search" (4) starts a VOICE_ASSIST activity our launcher catches; long press: nothing
                write(c, "key_menu_action", "4"); write(c, "key_menu_long_press_action", "0")
                AssistPin.apply(c, true)
            } else if (saved != null) {
                val snap = org.json.JSONObject(saved)
                keys.forEach { write(c, it, if (snap.isNull(it)) null else snap.getString(it)) }
                Store.setMenuKeySaved(c, null)
                AssistPin.apply(c, false)
            }
        } catch (e: Exception) { Log.log(c, "menu key setting unavailable: ${e.javaClass.simpleName}") }
    }

    fun isDisabled(c: Context) = read(c, "key_menu_action") == "4"
}

/** Makes our launcher the one and only handler of VOICE_ASSIST, so the left key never shows a chooser. */
const val VOICE_ASSIST = "android.intent.action.VOICE_ASSIST"
const val WEB_SEARCH = "android.speech.action.WEB_SEARCH" // what DumberOS starts for the "voice search" key action

object AssistPin {
    fun apply(c: Context, on: Boolean) {
        val dpm = Dpm.dpm(c); val admin = Dpm.admin(c)
        try {
            if (!on) return // the pin is cleared with the Home pin when the Home app changes back
            for (a in listOf(VOICE_ASSIST, WEB_SEARCH)) {
                val f = IntentFilter(a).apply { addCategory(Intent.CATEGORY_DEFAULT) }
                dpm.addPersistentPreferredActivity(admin, f, ComponentName(c, io.github.durkimat.phoneguard.incall.KeyRouter::class.java))
            }
        } catch (e: Exception) { Log.log(c, "assist pin failed: ${e.javaClass.simpleName}") }
    }
}

/** Which Home app is the default. Set explicitly, because a second Home app makes Android ask every time. */
/**
 * The phone's location is switched off while the Nokia screens are in use: nothing there needs it (the weather is for a place
 * chosen in HA), and Android's own services ask for it now and then, which pops a location icon into the status bar.
 */
object LocationLock {
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("locationlock", Context.MODE_PRIVATE)

    fun set(c: Context, off: Boolean) {
        try {
            val lm = c.getSystemService(android.location.LocationManager::class.java)
            val p = prefs(c)
            if (off) {
                if (!p.contains("was")) p.edit().putBoolean("was", lm.isLocationEnabled).apply()
                if (lm.isLocationEnabled) Dpm.dpm(c).setLocationEnabled(Dpm.admin(c), false)
            } else if (p.contains("was")) {
                if (p.getBoolean("was", true) && !lm.isLocationEnabled) Dpm.dpm(c).setLocationEnabled(Dpm.admin(c), true)
                p.edit().remove("was").apply()
            }
        } catch (e: Exception) { Log.log(c, "location lock: ${e.javaClass.simpleName} ${e.message}") }
    }

    /** A mode that asks for position reports needs the switch on, however it came to be off. */
    fun require(c: Context) {
        try {
            val lm = c.getSystemService(android.location.LocationManager::class.java)
            if (!lm.isLocationEnabled) { Dpm.dpm(c).setLocationEnabled(Dpm.admin(c), true); Log.log(c, "location switched on: this mode reports position") }
        } catch (e: Exception) { Log.log(c, "location on: ${e.javaClass.simpleName} ${e.message}") }
    }

    /** Android's Wi-Fi scan only works with the location switch on. While the Wi-Fi screen is open the switch is lent on, then put back by [giveBack]. */
    fun borrow(c: Context) {
        try {
            val lm = c.getSystemService(android.location.LocationManager::class.java)
            if (!lm.isLocationEnabled) { Dpm.dpm(c).setLocationEnabled(Dpm.admin(c), true); prefs(c).edit().putBoolean("lent", true).apply() }
        } catch (e: Exception) { Log.log(c, "location lend: ${e.javaClass.simpleName}") }
    }

    fun giveBack(c: Context) {
        try {
            val p = prefs(c)
            if (!p.getBoolean("lent", false)) return
            p.edit().remove("lent").apply()
            val eff = io.github.durkimat.phoneguard.core.Engine.effective(Store.config(c), Store.boost(c), Clock.now())
            if (eff.location == "off" && !io.github.durkimat.phoneguard.core.Engine.whereTo(io.github.durkimat.phoneguard.Store.config(c), Clock.now()) && !Tracker.active(c)) Dpm.dpm(c).setLocationEnabled(Dpm.admin(c), false)
        } catch (e: Exception) { Log.log(c, "location give back: ${e.javaClass.simpleName}") }
    }
}

/**
 * No notification cards on the lock screen while the Nokia screens are in use: they get in the way of the look (and show Android's own
 * notes, such as the one about permissions an organisation granted). This uses the same setting as Settings > Display > Lock screen
 * (the device-admin keyguard switch was refused for this admin), is put back afterwards, and is set again at every evaluation.
 */
object LockScreenNotes {
    /** Notifications, and the media card (Spotify) that Android 14 shows on the lock screen; the phone's own Music screen replaces both. */
    private val KEYS = mapOf("lock_screen_show_notifications" to "was", "media_controls_lock_screen" to "was_media")
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("lockscreen", Context.MODE_PRIVATE)

    fun set(c: Context, hidden: Boolean) {
        val r = c.contentResolver
        val p = prefs(c)
        for ((key, saved) in KEYS) {
            try {
                if (hidden) {
                    if (!p.contains(saved)) p.edit().putInt(saved, Settings.Secure.getInt(r, key, 1)).apply()
                    if (Settings.Secure.getInt(r, key, 1) != 0) Settings.Secure.putInt(r, key, 0)
                } else if (p.contains(saved)) {
                    Settings.Secure.putInt(r, key, p.getInt(saved, 1))
                    p.edit().remove(saved).apply()
                }
            } catch (e: Exception) { Log.log(c, "lock screen $key: ${e.javaClass.simpleName} ${e.message?.take(60)}") }
        }
    }
}

/** No pop-up banners over the Nokia screens (notifications are listed on the phone's own Notifications screen instead). */
object HeadsUp {
    private const val KEY = "heads_up_notifications_enabled"
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("headsup", Context.MODE_PRIVATE)

    fun set(c: Context, off: Boolean) {
        try {
            val r = c.contentResolver
            val p = prefs(c)
            if (off) {
                if (!p.contains("was")) p.edit().putInt("was", Settings.Global.getInt(r, KEY, 1)).apply()
                if (Settings.Global.getInt(r, KEY, 1) != 0) Settings.Global.putInt(r, KEY, 0)
            } else if (p.contains("was")) {
                Settings.Global.putInt(r, KEY, p.getInt("was", 1))
                p.edit().remove("was").apply()
            }
        } catch (e: Exception) { Log.log(c, "heads-up setting: ${e.javaClass.simpleName} ${e.message?.take(60)}") }
    }
}

/** Crash and "isn't responding" boxes are never shown (nothing on a keypad phone could answer them). */
object ErrorDialogs {
    private const val KEY = "hide_error_dialogs"
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("errordialogs", Context.MODE_PRIVATE)

    fun set(c: Context, hidden: Boolean) {
        try {
            val r = c.contentResolver
            val p = prefs(c)
            if (hidden) {
                if (!p.contains("was")) p.edit().putInt("was", Settings.Global.getInt(r, KEY, 0)).apply()
                if (Settings.Global.getInt(r, KEY, 0) != 1) Settings.Global.putInt(r, KEY, 1)
            } else if (p.contains("was")) {
                Settings.Global.putInt(r, KEY, p.getInt("was", 0))
                p.edit().remove("was").apply()
            }
        } catch (e: Exception) { Log.log(c, "error dialogs setting: ${e.javaClass.simpleName} ${e.message?.take(60)}") }
    }
}

/**
 * The catch-all "no pop-ups" baseline (docs/no-popups.md), applied at every evaluation whatever the mode or config: no heads-up banners and
 * no crash boxes. (The image sets the same two settings at first boot and patches the system's own device-admin location notice away;
 * the detector in NoteService/F2Service logs whatever still appears, so leaks are found by looking at the log, not by the owner.)
 */
object NoPopups {
    fun baseline(c: Context) { HeadsUp.set(c, off = true); ErrorDialogs.set(c, hidden = true); MotionWake.set(c, off = true) }
    fun release(c: Context) { HeadsUp.set(c, false); ErrorDialogs.set(c, false); MotionWake.set(c, false) }
}

/**
 * The screen wakes only for the power key, a call and an alarm, like an old Nokia: not when the phone is lifted, tapped or moved. Every
 * Android and LineageOS setting that wakes it that way is switched off (and the original put back on release). A setting that is not
 * there is written as 0 as well, because the phone's built-in default for it can be "on". Lineage's own table is only ever inserted into
 * (see [HardKeys]).
 */
object MotionWake {
    private val secure = listOf("wake_gesture_enabled", "doze_pulse_on_pick_up", "doze_pulse_on_double_tap", "doze_wake_screen_gesture", "doze_wake_display_gesture",
        "doze_quick_pickup_gesture", "doze_tap_screen_gesture", "doze_always_on", "double_tap_to_wake", "proximity_on_wake")
    private val lineage = listOf("doze_pulse_on_pick_up", "double_tap_to_wake", "proximity_on_wake", "tap_to_wake")
    private val lineageUri = android.net.Uri.parse("content://lineagesettings/secure")
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("motionwake", Context.MODE_PRIVATE)

    private fun lineageRead(c: Context, name: String): Int? = try {
        c.contentResolver.query(lineageUri, arrayOf("value"), "name=?", arrayOf(name), null)?.use { if (it.moveToFirst()) it.getString(0)?.toIntOrNull() else null }
    } catch (_: Exception) { null }

    fun set(c: Context, off: Boolean) {
        val r = c.contentResolver; val p = prefs(c)
        for (key in secure) try {
            val now = Settings.Secure.getInt(r, key, -1)
            if (off) {
                if (!p.contains("s_$key")) p.edit().putInt("s_$key", now).apply()
                if (now != 0) Settings.Secure.putInt(r, key, 0)
            } else if (p.contains("s_$key")) {
                if (p.getInt("s_$key", -1) >= 0) Settings.Secure.putInt(r, key, p.getInt("s_$key", 0))
                p.edit().remove("s_$key").apply()
            }
        } catch (_: Exception) { }   // a setting this build does not have is skipped
        for (key in lineage) try {
            val now = lineageRead(c, key) ?: -1
            if (off) {
                if (!p.contains("l_$key")) p.edit().putInt("l_$key", now).apply()
                if (now != 0) c.contentResolver.insert(lineageUri, android.content.ContentValues().apply { put("name", key); put("value", "0") })
            } else if (p.contains("l_$key")) {
                if (p.getInt("l_$key", -1) >= 0) c.contentResolver.insert(lineageUri, android.content.ContentValues().apply { put("name", key); put("value", p.getInt("l_$key", 0).toString()) })
                p.edit().remove("l_$key").apply()
            }
        } catch (_: Exception) { }
    }
}

/** A keypad phone has no sideways mode: keep the screen upright while the Nokia screens are in use, and put the setting back after. */
object RotationLock {
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("rotation", Context.MODE_PRIVATE)

    fun set(c: Context, locked: Boolean) {
        try {
            val r = c.contentResolver
            val p = prefs(c)
            if (locked) {
                if (!p.contains("auto")) p.edit().putInt("auto", Settings.System.getInt(r, Settings.System.ACCELEROMETER_ROTATION, 1)).apply()
                Settings.System.putInt(r, Settings.System.ACCELEROMETER_ROTATION, 0)
                Settings.System.putInt(r, Settings.System.USER_ROTATION, 0)
            } else if (p.contains("auto")) {
                Settings.System.putInt(r, Settings.System.ACCELEROMETER_ROTATION, p.getInt("auto", 1))
                p.edit().remove("auto").apply()
            }
        } catch (e: Exception) { Log.log(c, "rotation lock: ${e.javaClass.simpleName} ${e.message}") }
    }
}

object HomeApp {
    private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    /** The launcher used when we are not showing ours: the system's own, never ours. */
    fun normalHome(c: Context): ComponentName? {
        val all = c.packageManager.queryIntentActivities(homeIntent(), 0).map { it.activityInfo }
            .filter { it.packageName != c.packageName && it.packageName != "com.android.settings" }
        val pick = all.firstOrNull { it.packageName == "com.android.launcher3" } ?: all.firstOrNull() ?: return null
        return ComponentName(pick.packageName, pick.name)
    }

    fun target(c: Context, nokia: Boolean): ComponentName? =
        if (nokia) ComponentName(c, LauncherActivity::class.java) else normalHome(c)

    fun apply(c: Context, nokia: Boolean) {
        val want = target(c, nokia) ?: return
        val now = c.packageManager.resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        if (now != null && now.packageName == want.packageName && now.name == want.className) return
        val dpm = Dpm.dpm(c); val admin = Dpm.admin(c)
        try {
            for (pkg in setOf(c.packageName, "com.android.launcher3", want.packageName)) dpm.clearPackagePersistentPreferredActivities(admin, pkg)
            val f = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) }
            dpm.addPersistentPreferredActivity(admin, f, want)
            Log.log(c, "Home app is now ${want.packageName}")
        } catch (e: Exception) { Log.log(c, "could not set the Home app: ${e.javaClass.simpleName}") }
    }
}

/** A transparent full-screen window that swallows every touch. Keys are unaffected. */
object TouchBlocker {
    private val main = Handler(Looper.getMainLooper())
    private var view: View? = null
    @Volatile var wanted = false

    fun canDraw(c: Context) = Settings.canDrawOverlays(c)

    fun set(c: Context, block: Boolean) {
        wanted = block
        val app = c.applicationContext
        main.post {
            if (block && view == null) {
                if (!canDraw(app)) { Log.log(app, "touch blocking wanted but draw-over-apps is not granted"); return@post }
                val v = View(app).apply { setOnTouchListener { _, _ -> true } }
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT,
                )
                try { app.getSystemService(WindowManager::class.java).addView(v, lp); view = v; Log.log(app, "touch blocked") }
                catch (e: Exception) { Log.log(app, "touch overlay failed: ${e.javaClass.simpleName}") }
            } else if (!block && view != null) {
                try { app.getSystemService(WindowManager::class.java).removeView(view) } catch (_: Exception) { }
                view = null; Log.log(app, "touch enabled")
            }
        }
    }

    fun isOn() = view != null
}

/** Lock-task ("kiosk") mode: stay inside the allowed apps, no recents, no power menu. */
object Kiosk {
    /** Apps that must run for calls, typing and permission questions to work inside the lock. */
    private val infrastructure = listOf(
        "com.android.server.telecom", "com.android.phone", "com.android.dialer", "com.android.contacts",
        "io.github.sspanak.tt9", "com.google.android.gms", "com.android.permissioncontroller",
        "com.android.providers.telephony", "com.android.emergency",
    )

    fun locked(c: Context) = c.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_LOCKED

    fun apply(c: Context, on: Boolean, visible: Set<String>) {
        val dpm = Dpm.dpm(c); val admin = Dpm.admin(c)
        try {
            if (!on) {
                val was = locked(c)
                dpm.setLockTaskPackages(admin, emptyArray())
                dpm.setLockTaskFeatures(admin, 0)
                if (was) {
                    Log.log(c, "kiosk off, back to the Home app")
                    c.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                return
            }
            dpm.setLockTaskPackages(admin, (visible + infrastructure + c.packageName).toTypedArray())
            // Everything off except the keyguard: lock-task otherwise switches the PIN screen off, so a
            // child could lock the phone and wake it without ever needing the PIN.
            dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD)
            if (!locked(c)) {
                val i = Intent(c, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                c.startActivity(i, ActivityOptions.makeBasic().apply { setLockTaskEnabled(true) }.toBundle())
                Log.log(c, "kiosk on")
            }
        } catch (e: Exception) { Log.log(c, "kiosk change failed: ${e.javaClass.simpleName}: ${e.message}") }
    }
}

/**
 * Runtime permissions an allowed app would otherwise ask for on first use. With touch off a prompt
 * cannot be answered reliably, so a device owner answers them in advance. Only non-sensor groups:
 * camera, microphone and location stay a parent's decision.
 */
object Pregrant {
    private val ok = setOf(
        "android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS", "android.permission.GET_ACCOUNTS",
        "android.permission.READ_CALL_LOG", "android.permission.WRITE_CALL_LOG", "android.permission.CALL_PHONE",
        "android.permission.READ_PHONE_STATE", "android.permission.READ_PHONE_NUMBERS", "android.permission.ANSWER_PHONE_CALLS",
        "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS", "android.permission.READ_SMS",
        "android.permission.RECEIVE_MMS", "android.permission.RECEIVE_WAP_PUSH", "android.permission.POST_NOTIFICATIONS",
        "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO",
    )

    fun run(c: Context, pkgs: Set<String>) {
        val dpm = Dpm.dpm(c); val admin = Dpm.admin(c)
        var done = 0
        for (pkg in pkgs) {
            val info = try { c.packageManager.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS) } catch (_: Exception) { continue }
            val key = "$pkg:${info.longVersionCode}"
            if (key in Store.pregranted(c)) continue
            for (perm in info.requestedPermissions.orEmpty()) {
                if (perm in ok) try { dpm.setPermissionGrantState(admin, pkg, perm, android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED); done++ } catch (_: Exception) { }
            }
            Store.addPregranted(c, key)
        }
        // our own camera needs the camera and microphone without a prompt (the keypad cannot answer one)
        for (perm in listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO", "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO")) {
            if (c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) continue // see Enforcer.grantOwnPermissions: no notice for what the image already grants
            try { dpm.setPermissionGrantState(admin, c.packageName, perm, android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) } catch (_: Exception) { }
        }
        if (done > 0) Log.log(c, "pre-granted $done permissions")
    }
}
