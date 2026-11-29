package io.github.durkimat.phoneguard.launcher

import android.content.Context

/** The skin for a screen that stands outside the launcher: a call, a ringing alarm, the power menu. */
object OverlaySkins {
    /**
     * Sets [model] up with [look] (null before the first unlock: the plain defaults) and gives the skin that draws it. [redraw] is
     * called when calm cards' wallpaper becomes ready. If calm cards fails while drawing, [broken] is called: a call or an alarm
     * must still be shown and answered, so the caller then uses the Nokia skin.
     */
    fun make(c: Context, model: LauncherModel, look: Look?, redraw: () -> Unit, broken: () -> Unit): PaintedSkin {
        if (look != null) { model.theme = look.theme; model.font = look.font; model.accent = look.accent; model.style = look.style }
        return when (look?.skin) {
            "mac" -> MacSkin()
            "calm" -> CalmSkin { m -> io.github.durkimat.phoneguard.calm.CalmState.want(c, io.github.durkimat.phoneguard.calm.Walls.safe(c, m.wallId), m.style.calmAccent, redraw) }
                .also { it.onBroken = { _ -> model.theme = Themes.DEFAULT; broken() } }
            else -> NokiaSkin()
        }
    }
}
