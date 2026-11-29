package io.github.durkimat.phoneguard.calm

import android.graphics.Bitmap
import io.github.durkimat.phoneguard.launcher.Theme
import io.github.durkimat.phoneguard.launcher.Themes

/**
 * A theme's colours for the screens that are drawn outside the launcher (the gallery, the camera, the lock cover...). For every
 * theme but calm cards they are simply the theme's own; calm cards' come from the wallpaper the launcher has prepared.
 */
object CalmColours {
    fun theme(id: String?): Theme {
        val t = Themes.byId(id)
        if (t.skin != "calm") return t
        val p = CalmState.ready?.plan ?: return t
        return t.copy(lcd = p.paper, ink = p.ink, desk = p.paper, desk2 = p.paper, accent = p.selected)
    }

    /** The chosen row's background and words, for calm cards; null for the other themes. */
    fun chosen(id: String?): Pair<Int, Int>? = if (Themes.byId(id).skin == "calm") CalmState.ready?.plan?.let { it.selected to it.onSelected } else null

    /** The wallpaper as it lies behind menus, for calm cards; null for the other themes, and until it is ready. */
    fun backdrop(id: String?): Bitmap? = if (Themes.byId(id).skin == "calm") CalmState.ready?.menuBack else null
    fun glass(id: String?): Bitmap? = if (Themes.byId(id).skin == "calm") CalmState.ready?.menuGlass else null
}
