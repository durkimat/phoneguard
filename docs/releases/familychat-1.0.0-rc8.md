# Family Chat 1.0.0-rc8 (test build)

- **Fix: Family Chat hung up every WhatsApp call to the linked account.** It declined incoming calls, and WhatsApp treats a
  decline from a linked device as a decline for the whole account. It no longer declines any call.
- **New: Check for updates**, in the PIN-protected Admin screen. It fetches the newest release from GitHub, checks the
  download, and Android asks you to confirm the install. The first time, Android also asks you to allow Family Chat to
  install apps. Nothing is checked unless you ask.

This one has to be installed by hand, over the current app; chats and settings are kept.
