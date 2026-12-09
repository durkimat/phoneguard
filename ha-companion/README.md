# Phone Guard Companion for Home Assistant

A custom integration that connects Home Assistant to your Phone Guard companion. For each phone it creates a device with:

- a **device tracker** showing the phone's last reported position (attach it to a Person to see where they are);
- a **battery** sensor, a **last seen** timestamp and a **current mode** sensor;
- a **Mode** select, which overrides the phone's mode or, with "Follow timetable", hands control back to the timetable;
- a **Tracking** sensor showing whether the phone is `off`, `waiting`, `tracking` or `stopping`, with an `until` attribute giving the time tracking ends when known;
- a **Track now** button, which asks the phone to report its position for 5 minutes, and a **Stop tracking** button, which ends tracking;
- a **Ring phone** button, which makes the phone ring loudly, even on silent;
- a **Message** notify entity, which shows a short message on the phone (see below);
- binary sensors for **Charging** (with a `plug` attribute), **System update available** and **App update available**;
- sensors for **Connection** (Wi-Fi, mobile data or none), **Next alarm**, **Ringer**, **Screen time today** (minutes), **Security patch** and, as a diagnostic, **App version**.

- a **Phone Guard card** for dashboards (see below).

Any of these the companion does not report (for example, from an older companion) show as unknown.

Phones added to the companion appear without restarting Home Assistant. Phones that are removed become unavailable. The integration polls the companion once a minute (every 15 seconds while a phone is being tracked) and backs off if it is rate limited. The device tracker's `position_taken` attribute gives the time the current position was taken.

## The Phone Guard card

The integration includes a dashboard card that lists every Phone Guard phone with **Find**, **Track now** and **Message** buttons, plus where the phone is and its battery. Phones are found automatically, so a phone added later appears without editing the card. After installing or updating, reload the browser once, then add a card of type **Phone Guard** (or, in the YAML editor, `type: custom:phoneguard-card`; an optional `title:` changes the heading). The buttons need a key with write access.

## Create an access key

1. Open the Phone Guard parent page.
2. Go to **Settings**, then **Home Assistant**.
3. Create an access key. A read-only key lets Home Assistant see your phones; a key with write access is also needed to change modes, to press the Track now, Stop tracking and Ring phone buttons, and to send messages.
4. Copy the key. It starts with `pgk_`.

## Install (HACS)

1. In HACS, open the three-dot menu and choose **Custom repositories**.
2. Add `https://github.com/durkimat/phoneguard-ha` with the type **Integration**.
3. Find **Phone Guard Companion**, download it, and restart Home Assistant.

HACS offers later versions as updates. The companion needs to be version 0.20.0 or newer. The Track now, Stop tracking, Ring phone and Message features need version 0.21.0 or newer.

## Add the integration

1. Go to **Settings**, then **Devices and services**, and select **Add integration**.
2. Search for **Phone Guard Companion**.
3. Enter the HTTPS address of your companion (for example `https://name.workers.dev`) and the access key.

If the key is later revoked or replaced, Home Assistant asks you to reauthenticate. Enter the new key when prompted. Only one entry is allowed per companion address.

## Track a phone now

Press **Track now** on a phone's device to ask it for its position for the next 5 minutes. Press **Stop tracking** to end the session early. Pressing either button needs an access key with write access.

The phone starts tracking at its next check-in with the companion. That is up to about a minute while the phone is in use, and up to 15 minutes while it is idle. The Tracking sensor shows `waiting` until then, then `tracking`, and `stopping` while the phone winds down. While any phone is waiting, tracking or stopping, the integration polls the companion every 15 seconds instead of every minute, so the state and the device tracker update promptly.

A button reports an error if the access key is read-only, or if the companion is older than 0.21.0 and does not support tracking yet.

Example dashboard card for a Track now button, using the tile card (replace `alex_s_phone` with your phone's entity name):

```yaml
type: tile
entity: button.alex_s_phone_track_now
name: Track now
icon: mdi:crosshairs-gps
tap_action:
  action: call-service
  service: button.press
  target:
    entity_id: button.alex_s_phone_track_now
```

The same button can be shown with a button card:

```yaml
type: button
entity: button.alex_s_phone_track_now
name: Track now
show_state: false
tap_action:
  action: call-service
  service: button.press
  target:
    entity_id: button.alex_s_phone_track_now
```

## Ring a phone or send it a message

Press **Ring phone** on a phone's device to make it ring loudly, even on silent.

The **Message** entity sends a short message to the phone. Use the `notify.send_message` action and target the phone's Message entity. The message is up to 200 characters and cannot be empty. The optional `title` is shown as the sender line on the phone. The phone can hold only five messages waiting to be read, so a sixth is refused until it has read some of them.

A ring or message reaches the phone at its next check-in with the companion: about a minute while the phone is in use, and up to 5 to 15 minutes while it is idle.

Example automation that tells you when the washing machine has finished, using the Message entity of your phone:

```yaml
alias: Washing machine finished
triggers:
  - trigger: state
    entity_id: binary_sensor.washing_machine_running
    from: "on"
    to: "off"
actions:
  - action: notify.send_message
    target:
      entity_id: notify.alex_s_phone_message
    data:
      title: Home
      message: The washing machine has finished.
```

## Attach the location to a Person

1. Go to **Settings**, then **People**, and open the person.
2. Under **Track device**, choose the device tracker for the phone (its name matches the phone's name).

## Privacy

The integration reads each phone's position, battery level, last-seen time, tracking state, charging state, connection, next alarm, ringer mode, screen time, security patch and update availability. Home Assistant records these in its history database, as it does for any device tracker, so the location history of your phones is kept in Home Assistant's history. Anyone who can read that history can see it. Diagnostics downloads redact the access key, the companion address, phone names, modes, locations and next alarm times.

## Development

Unit tests for the API client run without Home Assistant:

```
python -m venv /tmp/pg-companion-venv
/tmp/pg-companion-venv/bin/pip install aiohttp pytest
/tmp/pg-companion-venv/bin/python -m pytest tests
```
