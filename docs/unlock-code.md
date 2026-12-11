# Unlock code

A code made on the parent page and typed on the phone to move it to a mode for a while, with no data (design: BACKLOG, "Companion unlock code").

- **Switch on** per phone under Services, Unlock code. Choose which modes a code may unlock (Day by default; never more than you tick).
- **Make a code**: pick the mode and a length (30 min, 1 h, 2 h, 4 h). The page shows `*#NNNNNN`. It works once, from now until the end of the next 5-minute window (5 to 10 minutes, a little more if the phone's clock is off).
- **On the phone**: dial `*#`, the six digits, then OK or the green key. The phone moves to that mode for that long (a boost: the more open of the two wins) and goes back by itself. The digits never go to the network.
- **How it works**: HMAC-SHA256 over the window, mode and length with a per-phone key that reaches the phone in its config (`cfg.unlock`). A code for one mode or length does not work for another. Shared test values: `hub/unlock.js`, `core/UnlockCode.kt`.
- **Wrong tries**: 5 wrong codes in a row lock entry for 15 minutes, doubling at every further 5 (up to a day); a right code clears the count. A code already used is refused.
- **The parent sees** the last uses and the number of wrong tries, from the phone's next check-in.

Not yet checked on a real J36: typing the code in the dialler, the boost, the parent page forms by eye. A phone whose clock is wrong refuses codes. The clock is network-synced and the app cannot change it.
