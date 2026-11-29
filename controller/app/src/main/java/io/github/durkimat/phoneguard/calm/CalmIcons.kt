package io.github.durkimat.phoneguard.calm

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.PathParser

/** Simple line pictures for the calm menus, drawn for this app on a 64 by 64 grid. The names are the launcher's icon names. */
object CalmIcons {
    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    private val data: Map<String, String> by lazy {
        mapOf(
            "messages" to "M8 12h48v32H28L16 54V44H8z M18 23h28M18 33h18",
            "chat" to "M32 9c-13 0-23 9-23 21 0 5 2 9 5 13l-3 12 13-5c3 1 5 1 8 1 13 0 23-9 23-21S45 9 32 9z",
            "contacts" to circle(32f, 22f, 11f) + "M11 54c2-14 11-19 21-19s19 5 21 19",
            "calendar" to "M16 13h32a7 7 0 0 1 7 7v28a7 7 0 0 1-7 7H16a7 7 0 0 1-7-7V20a7 7 0 0 1 7-7zM9 26h46M20 7v12M44 7v12M19 36h6M30 36h6M41 36h6M19 45h6M30 45h6",
            "music" to "M24 46V13l28-6v32 " + circle(16f, 47f, 8f) + circle(44f, 40f, 8f) + "M24 23l28-6",
            "camera" to "M8 20h12l5-8h14l5 8h12v34H8z " + circle(32f, 36f, 11f),
            "apps" to "M9 9h19v19H9zM36 9h19v19H36zM9 36h19v19H9z " + circle(45.5f, 45.5f, 10f),
            "settings" to "M8 19h28M48 19h8M8 45h8M28 45h28 " + circle(42f, 19f, 6f) + circle(22f, 45f, 6f),
            "alarm" to circle(32f, 34f, 21f) + "M32 22v13l9 6M8 18l10-10M56 18L46 8",
            "calls" to "M17 8l10 3 2 14-7 5c4 9 9 14 18 18l5-7 11 4 1 10c-20 8-52-22-46-42z",
            "radio" to "M15 24h34a7 7 0 0 1 7 7v17a7 7 0 0 1-7 7H15a7 7 0 0 1-7-7V31a7 7 0 0 1 7-7z " + circle(22f, 40f, 8f) + "M37 35h11M37 45h11M16 24l28-15",
            "notes" to "M14 46h36c-6-6-5-11-6-19-1-8-6-13-12-13s-11 5-12 13c-1 8 0 13-6 19z M27 52c2 4 8 4 10 0",
            "mail" to "M14 15h36a6 6 0 0 1 6 6v22a6 6 0 0 1-6 6H14a6 6 0 0 1-6-6V21a6 6 0 0 1 6-6zM10 19l22 18 22-18",
            "games" to "M18 20h28c8 0 12 8 12 18 0 14-10 14-15 5H21c-5 9-15 9-15-5 0-10 4-18 12-18z M20 28v10M15 33h10 " + circle(42f, 30f, 2f) + circle(49f, 36f, 2f),
            "calculator" to "M18 8h28a5 5 0 0 1 5 5v38a5 5 0 0 1-5 5H18a5 5 0 0 1-5-5V13a5 5 0 0 1 5-5zM21 17h22v9H21zM22 36h2M31 36h2M40 36h2M22 46h2M31 46h2M40 46h2",
            "weather" to circle(40f, 21f, 9f) + "M18 52c-7 0-10-5-10-9 0-6 5-9 10-9 2-8 9-11 15-9 5 1 8 5 9 9 6 0 10 4 10 9s-4 9-10 9z",
            "sound" to "M10 24h10l14-12v40L20 40H10z M43 24c5 4 5 12 0 16 M49 17c10 8 10 22 0 30",
            "look" to circle(32f, 32f, 23f) + "M32 9v46M32 9c13 0 23 10 23 23s-10 23-23 23M38 20h8M38 32h12M38 44h8",
            "connections" to "M8 25c13-13 35-13 48 0M17 35c8-8 22-8 30 0M25 45c4-4 10-4 14 0 " + circle(32f, 53f, 2f),
            "phone" to "M21 7h22a5 5 0 0 1 5 5v40a5 5 0 0 1-5 5H21a5 5 0 0 1-5-5V12a5 5 0 0 1 5-5zM28 49h8",
            "text" to "M12 52L28 12h4l16 40M18 39h24",
            "battery" to "M10 20h38a4 4 0 0 1 4 4v16a4 4 0 0 1-4 4H10a4 4 0 0 1-4-4V24a4 4 0 0 1 4-4zM58 28v8M14 28v8M23 28v8M32 28v8",
            "lock" to "M15 28h34v27H15zM21 28v-8c0-15 22-15 22 0v8M32 38v8",
            "globe" to circle(32f, 32f, 23f) + "M9 32h46M32 9c-15 14-15 32 0 46M32 9c15 14 15 32 0 46",
            "about" to circle(32f, 32f, 23f) + "M32 29v17M32 18v2",
            "bluetooth" to "M20 20l24 22-12 12V10l12 12-24 22",
            "data" to "M22 52V14M22 14l-10 11M22 14l10 11M43 12v38M43 50l-10-11M43 50l10-11",
            "write" to "M12 52l3-13 28-28 10 10-28 28zM37 17l10 10",
            "gallery" to "M15 11h34a7 7 0 0 1 7 7v28a7 7 0 0 1-7 7H15a7 7 0 0 1-7-7V18a7 7 0 0 1 7-7zM10 48l15-15 11 11 7-7 13 13 " + circle(23f, 24f, 5f),
            "app" to "M14 12h36a6 6 0 0 1 6 6v28a6 6 0 0 1-6 6H14a6 6 0 0 1-6-6V18a6 6 0 0 1 6-6zM8 24h48",
        )
    }
    private val paths = HashMap<String, Path>()
    private val paint = lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND } }

    /** The picture [name], [size] across with its top left corner at ([x], [y]), both in canvas pixels. */
    fun draw(c: Canvas, name: String, x: Float, y: Float, size: Float, colour: Int, line: Float = 4f) {
        val path = paths.getOrPut(name) { PathParser.createPathFromPathData(data[name] ?: data.getValue("app")) }
        val p = paint.value
        p.color = colour; p.strokeWidth = line
        c.save(); c.translate(x, y); c.scale(size / 64f, size / 64f); c.drawPath(path, p); c.restore()
    }
}
