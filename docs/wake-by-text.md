# Waking a phone by text

A phone with mobile data off cannot be reached by the companion. A text can. When a parent asks for something that waits for the phone
(Track now, Ring, Message) and the phone will not check in for more than two minutes, the companion texts it. The text turns data on and
makes the phone check in at once; what to do then is fetched from the companion as usual. Nobody has to know it happens.

## The rule (companion)

- Runs after a successful Track now (start), Ring or Message.
- No text if: the phone is switched off for this (per phone, off by default), has no number, has not said it can be woken (`state.wake`),
  checked in less than 2 minutes ago (it is in use), its next check-in is 2 minutes away or less, or 3 texts went to it in the last hour.
- The next check-in is the next point of the phone's grid: the mode's sync cycle (`syncEvery`, app 0.8.0 and later), otherwise 15 minutes after the last one.
- Send failures are recorded and shown on the phone's page (last text and why it failed); they never stop the request.

## The text

`pg-wake NNNNNNNN`: eight digits from HMAC-SHA256 over a counter with a key only this phone and its companion hold (`hub/wake.js`, `core/WakeCode.kt`,
shared test values). The phone accepts a counter once, up to 20 ahead of the last it took. The key reaches the phone in its config
(`cfg.wake.key`) over the normal signed reply. The text means only "check in now", so a forged or replayed text can do no more than make the phone sync.

## On the phone

- `RECEIVE_SMS` is granted by the app (Enforcer) and, in new images, pre-granted (default-permissions xml).
- `WakeReceiver` takes a whole-message match that verifies, then runs a check-in (`WorkerLink.runAsync(..., "wake")`), which turns data on if needed.
- Hiding: Phone Guard's own text list and unread count skip a text only if the whole message has the shape AND its digits were taken (or would verify now).
  Anything else, including a similar-looking text, shows as a normal text. The messaging app's notification for it is cancelled without a sound.
- The phone's own Messages app still stores the text: only the default texting app can delete it.

## From the parent's own phone

Every phone that can be woken by text gets its key at its first check-in (so a text is possible the first time it is wanted). After Track now,
a Ring or a Message, if the phone will not check in for more than two minutes and the companion cannot send the text itself (no text service,
the switch is off, or the send failed), the page asks "Wake by text for quick tracking?". Yes opens the parent's texting app with the message
ready (asking for the phone's number the first time). The parent presses send.

"Wake by text" on the phone's page asks the companion for the next code (`/devices/<did>/wake/code`) and opens the parent's texting app with
the number and `pg-wake NNNNNNNN` typed in (an `sms:` link); the parent presses send. Pressing it again within 5 minutes gives the same code, so the
phone's allowance of 20 codes ahead is not used up. It needs no text service account and is the fallback when Cosmic is out of credit.

## The service

Cosmic SMS (`hub/cosmic.js`): each family signs up for its own account, adds a little credit and enters the username and API password in
Settings, Text messages. The password is kept by the companion and never sent back to a page. Text length is under 20 characters; GSM-7 is forced.
Cosmic documents its status ids but not its error body, so a failure is shown as the status it gave.

## Not yet checked

A real text from Cosmic to a real J36 (receive, hide, data on, check-in), and the parent page forms by eye.
