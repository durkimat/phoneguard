package io.github.durkimat.phoneguard.calm

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import io.github.durkimat.phoneguard.launcher.*

/**
 * Calm cards: the wallpaper behind everything, words on glass, one highlight colour taken from the picture. It frames the same
 * painted screens as the other looks, with the same positions, so every screen has the theme's colours, type and glass; Home,
 * the main menu, lists and Now playing are drawn its own way. [lookFor] gives the prepared wallpaper (null while the first one
 * is being made: the screen is then plain).
 */
class CalmChrome(private val lookFor: (LauncherModel) -> CalmLook?) : Chrome {
    private var look: CalmLook? = null
    private val pane = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shaders = HashMap<Bitmap, BitmapShader>()
    private val matrix = Matrix()
    private var home = false
    /** The theme's colours before there is a wallpaper to take them from. */
    private val waiting = Triple(0xFF18222E.toInt(), -0x1, 0xFFB9D6F2.toInt())
    /** Where the menu's cards or headings were, so that a move glides there. */
    private var shownAt = 0f
    private var movedAt = 0L
    private var movedFrom = 0f
    private var glidingOn: Screen? = null

    private val pale get() = look?.plan?.pale == true
    private val chosen: Pair<Int, Int> get() = look?.plan?.let { it.selected to it.onSelected } ?: (waiting.third to waiting.first)

    override fun palette(m: LauncherModel): Triple<Int, Int, Int> {
        look = lookFor(m)
        val p = look?.plan ?: return waiting
        return Triple(p.paper, p.ink, m.accent ?: p.selected)
    }

    /** A box that is a window onto one of the prepared pictures, which lie under the whole screen. */
    private fun glass(c: Canvas, picture: Bitmap?, l: Float, t: Float, r: Float, b: Float, round: Float, u: Float, outline: Boolean = true) {
        val box = RectF(l * u, t * u, r * u, b * u)
        if (picture == null) { solid.color = 0x22FFFFFF; c.drawRoundRect(box, round * u, round * u, solid) }
        else {
            val s = shaders.getOrPut(picture) { if (shaders.size > 6) shaders.clear(); BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            matrix.setScale(u, u); s.setLocalMatrix(matrix); pane.shader = s
            c.drawRoundRect(box, round * u, round * u, pane)
        }
        if (outline && round > 0) {
            edge.color = if (pale) 0xBFFFFFFF.toInt() else 0x2EFFFFFF; edge.strokeWidth = 1.5f * u
            c.drawRoundRect(box, round * u, round * u, edge)
        }
    }

    private fun filled(c: Canvas, colour: Int, l: Float, t: Float, r: Float, b: Float, round: Float, u: Float) {
        solid.color = colour; c.drawRoundRect(RectF(l * u, t * u, r * u, b * u), round * u, round * u, solid)
    }

    /** The screens whose words are all in their own boxes (rows, cards, the player): the others get one sheet of glass behind them. */
    private fun ownBoxes(m: LauncherModel): Boolean = m.screen == Screen.HOME || (m.screen == Screen.MENU && m.layout != Layout.GRID) || m.menuStyled ||
        (m.layout == Layout.LIST && m.rows.isNotEmpty() && m.screen != Screen.KEYHELP) || (m.screen == Screen.MUSIC && m.music.active)

    override fun background(pen: Pen, c: Canvas, t: Theme, m: LauncherModel, u: Float) {
        home = m.screen == Screen.HOME
        val l = look
        val picture = if (home) l?.wall else l?.menuBack
        if (picture != null) c.drawBitmap(picture, null, RectF(0f, 0f, 480 * u, 640 * u), pane.also { it.shader = null })
        // the status line and the line of the two keys sit on strips of glass
        if (!home || l?.plan?.barsBoxed == true) {
            val g = if (home) l?.homeGlass else l?.menuGlass
            glass(c, g, 0f, 0f, 480f, 46f, 0f, u, false); glass(c, g, 0f, 576f, 480f, 640f, 0f, u, false)
        }
    }

    override fun sheet(pen: Pen, c: Canvas, m: LauncherModel, u: Float) {
        if (!ownBoxes(m)) {
            val under = m.screen == Screen.WRITE || m.screen == Screen.CALL || m.screen == Screen.DIAL || m.screen == Screen.RING // no title box above these
            glass(c, look?.menuGlass, 5f, if (under) 50f else 103f, 475f, 573f, 20f, u)
        }
    }

    override fun barRule(): Boolean = true
    override val corner = 16f

    override val homeShift = 8f

    override fun homeBack(pen: Pen, c: Canvas, m: LauncherModel, i: HomeInfo, u: Float) {
        val g = look?.homeGlass
        // one width and one gap between all of them (HomeCards)
        fun card(kind: String) { val (top, bottom) = HomeCards.of(kind); glass(c, g, HomeCards.LEFT, top, HomeCards.RIGHT, bottom, HomeCards.ROUND, u) }
        if (i.dataView != null) card("data")
        if (m.weather != null) card("weather")
        card("clock") // the clock, the alarm line and the date
        if (m.nowPages.isNotEmpty()) card("now")
        if (i.badges.isNotEmpty()) card("badge")
    }

    /** The chosen part of Home is outlined where its card is; a single count takes its own width within the counts' card. */
    override fun focus(pen: Pen, c: Canvas, target: LauncherModel.HomeTarget, u: Float): Boolean {
        edge.color = if (pale) chosen.first else pen.accent; edge.strokeWidth = 4f * u
        val box = if (target.b <= BAR_BOX_BOTTOM) RectF(target.l * u, target.t * u, target.r * u, target.b * u) else {
            val (top, bottom) = HomeCards.of(target.kind)
            val l = if (target.kind == "badge") maxOf(target.l, HomeCards.LEFT) else HomeCards.LEFT
            val r = if (target.kind == "badge") minOf(target.r, HomeCards.RIGHT) else HomeCards.RIGHT
            RectF(l * u, top * u, r * u, bottom * u)
        }
        val round = if (target.b <= BAR_BOX_BOTTOM) 12f else HomeCards.ROUND
        c.drawRoundRect(box, round * u, round * u, edge)
        return true
    }

    override fun title(pen: Pen, c: Canvas, s: String, u: Float): Boolean {
        val wide = minOf(pen.measureBold(s, 31f, LABEL) / u, 424f)
        glass(c, look?.menuGlass, 12f, 53f, 12f + wide + 30f, 99f, 15f, u)
        pen.marquee(c, s, 27f, 87f, 31f, wide + 1f, u, bold = true, color = pen.ink, role = LABEL)
        return true
    }

    override fun softKeys(pen: Pen, c: Canvas, left: String, right: String, u: Float): Boolean {
        if (left.isNotEmpty()) pen.text(c, left, 18f, 617f, 28f, u, bold = true, role = LABEL)
        if (right.isNotEmpty()) pen.text(c, right, 462f, 617f, 28f, u, bold = true, align = Paint.Align.RIGHT, role = LABEL)
        return true
    }

    override fun row(m: LauncherModel, idx: Int): RowStyle = RowStyle("", null, 30f, 420f)

    override fun rowBack(pen: Pen, c: Canvas, top: Float, height: Float, selected: Boolean, u: Float): Boolean {
        if (selected) filled(c, chosen.first, 12f, top + 1f, 468f, top + height - 5f, 16f, u)
        else glass(c, look?.menuGlass, 12f, top + 1f, 468f, top + height - 5f, 16f, u)
        return true
    }

    override fun selection(pen: Pen): Pair<Int, Int> = chosen

    override fun scrollBar(pen: Pen, c: Canvas, first: Int, total: Int, visible: Int, u: Float) {
        val span = 462f; val thumb = maxOf(30f, span * visible / total)
        val top = 106f + (span - thumb) * first / maxOf(1, total - visible)
        filled(c, pen.accent, 472f, top, 477f, top + thumb, 2.5f, u)
    }

    override fun notice(pen: Pen, c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, u: Float): Boolean = callout(pen, c, x0, y0, x1, y1, u)

    override fun callout(pen: Pen, c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, u: Float): Boolean {
        filled(c, 0x55000000, x0 + 1f, y0 + 6f, x1 + 1f, y1 + 6f, 24f, u) // a soft shadow lifts it off the screen
        filled(c, pen.lcd, x0, y0, x1, y1, 24f, u)
        edge.color = if (pale) 0x33000000 else 0x40FFFFFF; edge.strokeWidth = 1.5f * u
        c.drawRoundRect(RectF(x0 * u, y0 * u, x1 * u, y1 * u), 24f * u, 24f * u, edge)
        return true
    }

    /** What a menu card says under its name. */
    private fun hint(m: LauncherModel, i: HomeInfo, icon: String): Pair<String, String> = when (icon) {
        "messages" -> i.badges.filter { it.kind != BadgeKind.MISSED }.sumOf { it.count }.let { if (it > 0) "$it unread" to "" else "Texts and chats" to "" }
        "calls" -> i.badges.firstOrNull { it.kind == BadgeKind.MISSED }?.let { "${it.count} missed" to "" } ?: ("Calls and dialling" to "")
        "music" -> i.nowPlaying?.let { (if (it.playing) "Playing" else "Paused") to it.title } ?: ("Radio and Spotify" to "")
        "calendar" -> i.nextEvents.firstOrNull()?.let { "Next: ${it.prefix}" to it.title } ?: ("Your days" to "")
        "alarm" -> if (i.alarmText.isNotEmpty()) "Next alarm" to i.alarmText else "Alarms and timers" to ""
        "contacts" -> (if (m.contacts.isEmpty()) "People" else "${m.contacts.size} people") to ""
        "camera" -> "Take a photo" to ""
        "apps" -> "Games and tools" to ""
        "settings" -> "Sound, look" to "and this phone"
        else -> "" to ""
    }

    /** How far along a glide from the last menu position to [to] is: the position to draw now. */
    private fun glide(on: Screen, view: () -> Unit, to: Float, still: Boolean): Float {
        val now = System.currentTimeMillis()
        if (on != glidingOn) { glidingOn = on; shownAt = to; movedFrom = to; movedAt = 0L }
        if (to != shownAt) { movedFrom = if (now - movedAt < GLIDE_MS) shownAt else shownAt; movedAt = now; shownAt = to }
        val p = if (still) 1f else ((now - movedAt) / GLIDE_MS.toFloat()).coerceIn(0f, 1f)
        if (p < 1f) view()
        val eased = 1 - (1 - p) * (1 - p) * (1 - p)
        return movedFrom + (to - movedFrom) * eased
    }

    /** A menu row's words in two parts: "Wi-Fi: On" is the thing and how it stands. */
    private fun parts(label: String): Pair<String, String> = label.indexOf(": ").let { if (it < 0) label to "" else label.substring(0, it) to label.substring(it + 2) }

    /** The two lines a menu says about an entry. */
    private fun about(m: LauncherModel, i: HomeInfo, entry: LauncherModel.MenuEntry, index: Int): Pair<String, String> {
        if (m.screen == Screen.MENU && m.layout != Layout.CROSS) return hint(m, i, entry.icon)
        val playing = when (m.rowMarks.getOrNull(index)) { 2 -> "Playing"; 1 -> "Paused"; else -> "" }
        return parts(entry.label).second to playing
    }

    private fun screenIcon(m: LauncherModel): String = when (m.screen) {
        Screen.SETTINGS -> "settings"; Screen.LOOK -> "look"; Screen.SOUNDSET -> "sound"; Screen.THISPHONE -> "phone"; Screen.CONNECTIONS -> "connections"
        Screen.EXTRAS -> "apps"; Screen.MESSAGES -> "messages"; Screen.PHONEMENU -> "calls"; Screen.CLOCK -> "alarm"; Screen.GAMES -> "games"; Screen.MUSICMENU -> "music"
        else -> "app"
    }

    override fun mainMenu(pen: Pen, c: Canvas, m: LauncherModel, i: HomeInfo, u: Float, again: () -> Unit): Boolean {
        val style = m.style.calmMenu
        val entries = m.menuEntries
        if (style == "list" || entries.isEmpty() || (m.screen != Screen.MENU && !m.menuStyled)) return false
        val sel = m.selected.coerceIn(0, entries.size - 1)
        val still = m.style.calmMotion != "full" || !m.animationsOn()
        title(pen, c, if (m.screen == Screen.MENU) "Menu" else m.title, u)
        when (style) {
            "cards" -> cards(pen, c, m, i, entries, sel, glide(m.screen, again, sel.toFloat(), still), u)
            "cross" -> cross(pen, c, m, entries, sel, again, still, u)
            else -> preview(pen, c, m, i, entries, sel, u)
        }
        return true
    }

    private fun cards(pen: Pen, c: Canvas, m: LauncherModel, i: HomeInfo, entries: List<LauncherModel.MenuEntry>, sel: Int, at: Float, u: Float) {
        // the furthest first, so that the chosen card lies on top of its neighbours
        for (n in entries.indices.sortedByDescending { Math.abs(it - at) }) {
            val d = n - at
            if (Math.abs(d) > 1.6f) continue
            val x = 90f + d * 304f; val y = 118f
            val scale = 1f - .14f * minOf(1f, Math.abs(d))
            c.save(); c.scale(scale, scale, (x + 150f) * u, (y + 195f) * u)
            val on = n == sel
            if (on) filled(c, chosen.first, x, y, x + 300f, y + 390f, 28f, u) else glass(c, look?.menuGlass, x, y, x + 300f, y + 390f, 28f, u)
            val col = if (on) chosen.second else pen.ink
            val entry = entries[n]; val (a, b) = about(m, i, entry, n)
            val name = if (m.screen == Screen.MENU) entry.label else parts(entry.label).first
            CalmIcons.draw(c, entry.icon, (x + 90f) * u, (y + 56f) * u, 120f * u, col, 3f)
            if (on) pen.marquee(c, name, x + 16f, y + 250f, 38f, 268f, u, bold = true, color = col, center = true)
            else pen.text(c, pen.ellipsize(name, 270f, 38f), x + 150f, y + 250f, 38f, u, bold = true, align = Paint.Align.CENTER, color = col)
            pen.text(c, pen.ellipsize(a, 270f, 25f), x + 150f, y + 296f, 25f, u, align = Paint.Align.CENTER, color = col)
            pen.text(c, pen.ellipsize(b, 270f, 25f), x + 150f, y + 330f, 25f, u, align = Paint.Align.CENTER, color = col)
            c.restore()
        }
        // where you are in the row
        val gap = minOf(18f, 420f / maxOf(1, entries.size - 1)); val first = 240f - (entries.size - 1) * gap / 2
        for (n in entries.indices) {
            val x = first + n * gap
            filled(c, if (n == sel) pen.ink else (pen.ink and 0x00FFFFFF) or (0x66 shl 24), x - (if (n == sel) 8f else 4f), 540f, x + (if (n == sel) 8f else 4f), 548f, 4f, u)
        }
    }

    private fun preview(pen: Pen, c: Canvas, m: LauncherModel, i: HomeInfo, entries: List<LauncherModel.MenuEntry>, sel: Int, u: Float) {
        val entry = entries[sel]; val (a, b) = about(m, i, entry, sel)
        glass(c, look?.menuGlass, 12f, 108f, 468f, 300f, 22f, u)
        CalmIcons.draw(c, entry.icon, 34f * u, 156f * u, 96f * u, pen.ink, 3.5f)
        pen.text(c, pen.ellipsize(if (m.screen == Screen.MENU) entry.label else parts(entry.label).first, 300f, 32f), 152f, 188f, 32f, u, bold = true)
        pen.text(c, pen.ellipsize(a, 300f, 24f), 152f, 226f, 24f, u)
        pen.text(c, pen.ellipsize(b, 300f, 24f), 152f, 260f, 24f, u)
        val first = m.listFirst(4)
        for (k in 0 until 4) {
            val n = first + k
            val row = entries.getOrNull(n) ?: break
            val top = 308f + k * 66f
            rowBack(pen, c, top, 66f, n == sel, u)
            val col = if (n == sel) chosen.second else pen.ink
            CalmIcons.draw(c, row.icon, 28f * u, (top + 10f) * u, 40f * u, col)
            if (n == sel) pen.marquee(c, row.label, 84f, top + 41f, 31f, 372f, u, bold = true, color = col)
            else pen.text(c, pen.ellipsize(row.label, 370f, 31f), 84f, top + 41f, 31f, u, color = col)
        }
        if (entries.size > 4) scrollBar(pen, c, first, entries.size, 4, u)
    }

    /** The cross menu: headings across, what is under the chosen one in a list that scrolls. A menu behind it shows itself as the one heading. */
    private fun cross(pen: Pen, c: Canvas, m: LauncherModel, entries: List<LauncherModel.MenuEntry>, sel: Int, again: () -> Unit, still: Boolean, u: Float) {
        val main = m.screen == Screen.MENU
        val groups = if (main) m.crossGroups else listOf(CrossGroup(m.title, screenIcon(m), entries.indices.toList()))
        val g = groups.indexOfFirst { sel in it.entries }.coerceAtLeast(0)
        val at = if (main) glide(m.screen, again, g.toFloat(), still) else 0f
        glass(c, look?.menuGlass, 6f, 108f, 474f, 248f, 20f, u)
        c.save(); c.clipRect(6f * u, 108f * u, 474f * u, 248f * u)
        groups.forEachIndexed { n, group ->
            val x = 240f + (n - at) * 138f
            val on = n == g
            val size = if (on) 76f else 56f
            CalmIcons.draw(c, group.icon, (x - size / 2) * u, (158f - size / 2) * u, size * u, pen.ink, 3.5f)
            pen.text(c, pen.ellipsize(group.name, if (main) 130f else 440f, 28f), x, 228f, if (on) 28f else 23f, u, bold = on, align = Paint.Align.CENTER)
        }
        c.restore()
        val under = groups.getOrNull(g)?.entries.orEmpty()
        val here = under.indexOf(sel).coerceAtLeast(0)
        val first = (here - (CROSS_ROWS - 1)).coerceAtLeast(0)
        for (k in 0 until CROSS_ROWS) {
            val n = under.getOrNull(first + k) ?: break
            val top = 254f + k * 63f
            rowBack(pen, c, top, 63f, n == sel, u)
            val col = if (n == sel) chosen.second else pen.ink
            CalmIcons.draw(c, entries[n].icon, 30f * u, (top + 11f) * u, 36f * u, col)
            if (n == sel) pen.marquee(c, entries[n].label, 84f, top + 39f, 30f, 372f, u, bold = true, color = col)
            else pen.text(c, pen.ellipsize(entries[n].label, 370f, 30f), 84f, top + 39f, 30f, u, color = col)
        }
        if (under.size > CROSS_ROWS) { // a bar beside the list says there is more above or below
            val span = CROSS_ROWS * 63f - 6f; val thumb = maxOf(30f, span * CROSS_ROWS / under.size)
            val top = 255f + (span - thumb) * first / (under.size - CROSS_ROWS)
            filled(c, pen.accent, 472f, top, 477f, top + thumb, 2.5f, u)
        }
    }

    /** The player: the cover as it is (a picture of a note until there is one), and a panel of glass with the words and progress. */
    override fun nowPlaying(pen: Pen, c: Canvas, m: LauncherModel, u: Float): Boolean {
        val mu = m.music; val radio = m.provider == Provider.RADIO
        val art = m.art
        val logo = art?.kind == io.github.durkimat.phoneguard.music.ArtKind.LOGO
        val large = art != null && !logo && m.style.calmCover == "full"
        if (art != null && large) {
            // from under the title to the keys: the panel lies over it, see-through but still dark (or pale) enough for the words
            io.github.durkimat.phoneguard.music.ArtDraw.draw(c, art.bitmap, false, 0f, 101f * u, 480f * u, 576f * u, 0f, fill = true)
            filled(c, (pen.lcd and 0x00FFFFFF) or (SCRIM_ALPHA shl 24), 12f, 362f, 468f, 570f, 22f, u)
        } else {
            if (art != null) io.github.durkimat.phoneguard.music.ArtDraw.draw(c, art.bitmap, logo, 118f * u, 106f * u, 362f * u, 350f * u, 10f * u)
            else {
                glass(c, look?.menuGlass, 118f, 106f, 362f, 350f, 14f, u)
                CalmIcons.draw(c, if (radio) "radio" else "music", 180f * u, 168f * u, 120f * u, pen.ink, 3f)
            }
            glass(c, look?.menuGlass, 12f, 362f, 468f, 570f, 22f, u)
        }
        // the analyser stands just above the words, over the foot of the picture, and lets it show through
        if (m.spectrum) {
            val live = mu.playing && mu.thisPhone
            if (large) pen.spectrumOver(c, live, 24f, 456f, 354f, BLACK, WHITE, pen.accent, u)
            else pen.spectrumOver(c, live, 124f, 356f, 345f, BLACK, WHITE, if (pale) WHITE else pen.accent, u)
        }
        val name = mu.title.ifEmpty { if (radio && mu.station.isNotEmpty()) mu.station else "(no title)" }
        pen.marquee(c, name, 30f, 404f, 34f, 420f, u, bold = true, center = true)
        pen.marquee(c, mu.artist, 30f, 444f, 27f, 420f, u, center = true)
        val sub = when {
            radio -> mu.station.ifEmpty { "Internet Radio" } + (if (m.radioIndex >= 0) ", preset " + (m.radioIndex + 1) else "")
            mu.from.isNotEmpty() -> mu.from
            mu.device.isNotEmpty() && !mu.thisPhone -> "on " + mu.device
            !mu.album.equals(mu.title, true) -> mu.album
            else -> ""
        }
        pen.marquee(c, sub, 30f, 479f, 23f, 420f, u, center = true)
        if (!radio) {
            filled(c, (pen.ink and 0x00FFFFFF) or (0x44 shl 24), 36f, 504f, 444f, 512f, 4f, u)
            if (mu.durationMs > 0) filled(c, if (pale) chosen.first else pen.accent, 36f, 504f, 36f + 408f * (mu.positionMs.toFloat() / mu.durationMs).coerceIn(0f, 1f), 512f, 4f, u)
        }
        val clock = io.github.durkimat.phoneguard.music.MusicInfo
        pen.text(c, if (radio) "Live" else clock.clock(mu.positionMs), 36f, 549f, 24f, u)
        if (!radio && mu.durationMs > 0) pen.text(c, clock.clock(mu.durationMs), 444f, 549f, 24f, u, align = Paint.Align.RIGHT)
        // playing or paused
        solid.color = pen.ink
        if (mu.playing) c.drawPath(android.graphics.Path().apply { moveTo(230f * u, 526f * u); lineTo(256f * u, 541f * u); lineTo(230f * u, 556f * u); close() }, solid)
        else { c.drawRect(229f * u, 527f * u, 237f * u, 555f * u, solid); c.drawRect(245f * u, 527f * u, 253f * u, 555f * u, solid) }
        val on = listOfNotNull("shuffle".takeIf { !radio && mu.shuffle }, when { radio -> null; mu.repeat == "context" -> "repeat all"; mu.repeat == "track" -> "repeat one"; else -> null },
            m.sleepLabel.takeIf { it.isNotEmpty() }?.let { "sleep $it" })
        // what is switched on goes beside the title: nothing sits over a cover
        if (on.isNotEmpty()) pen.text(c, pen.ellipsize(on.joinToString("  "), 160f, 19f), 466f, 84f, 19f, u, align = Paint.Align.RIGHT)
        return true
    }

    companion object {
        private const val GLIDE_MS = 220L
        private const val CROSS_ROWS = 5
        /** How solid the panel over a large cover is: enough for 4.5 : 1 over the lightest and the darkest picture (GlassTest). */
        const val SCRIM_ALPHA = 184
        private const val BLACK = -0x1000000
        private const val WHITE = -0x1
    }
}
