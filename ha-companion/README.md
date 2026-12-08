# Phone Guard Companion for Home Assistant

A custom integration that connects Home Assistant to your Phone Guard companion. For each phone it creates a device with:

- a **device tracker** showing the phone's last reported position (attach it to a Person to see where they are);
- a **battery** sensor, a **last seen** timestamp and a **current mode** sensor;
- a **Mode** select, which overrides the phone's mode or, with "Follow timetable", hands control back to the timetable.

Phones added to the companion appear without restarting Home Assistant. Phones that are removed become unavailable. The integration polls the companion once a minute and backs off if it is rate limited.

## Create an access key

1. Open the Phone Guard parent page.
2. Go to **Settings**, then **Home Assistant**.
3. Create an access key. A read-only key lets Home Assistant see your phones; a key with write access is also needed to change modes from the Mode select.
4. Copy the key. It starts with `pgk_`.

## Install

1. Copy the `custom_components/phoneguard_companion` folder into the `custom_components` folder of your Home Assistant configuration directory.
2. Restart Home Assistant.

## Add the integration

1. Go to **Settings**, then **Devices and services**, and select **Add integration**.
2. Search for **Phone Guard Companion**.
3. Enter the HTTPS address of your companion (for example `https://name.workers.dev`) and the access key.

If the key is later revoked or replaced, Home Assistant asks you to reauthenticate. Enter the new key when prompted. Only one entry is allowed per companion address.

## Attach the location to a Person

1. Go to **Settings**, then **People**, and open the person.
2. Under **Track device**, choose the device tracker for the phone (its name matches the phone's name).

## Privacy

The integration reads each phone's position, battery level and last-seen time. Home Assistant records these in its history database, as it does for any device tracker, so the location history of your phones is kept in Home Assistant's history. Anyone who can read that history can see it. Diagnostics downloads redact the access key, the companion address, phone names, modes and locations.

## Development

Unit tests for the API client run without Home Assistant:

```
python -m venv /tmp/pg-companion-venv
/tmp/pg-companion-venv/bin/pip install aiohttp pytest
/tmp/pg-companion-venv/bin/python -m pytest tests
```
