package io.github.durkimat.phoneguard.launcher

/**
 * The pop-up standard (docs/ui-architecture.md, "Pop-ups"): a **notice** (a few words that go by themselves: [LauncherModel.notice]),
 * a **message** (stays until read), a **question** (the safe answer comes first and is chosen already) and a **picker** (the emoji box).
 * A message and a question are this.
 */
class Popup(val title: String, val body: String, val answers: List<String>, internal val onChoose: () -> Action,
    /** A message from the parent's phone: only OK closes it (Back and Home do not), so it is read before it goes. */
    val okOnly: Boolean = false) {
    val isQuestion: Boolean get() = answers.isNotEmpty()
}
