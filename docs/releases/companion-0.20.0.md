# Companion 0.20.0: Home Assistant access keys

- **Settings, Home Assistant**: create a key (shown once; read only, or read and switch modes; remove it at any time).
- A key opens only a small interface: each phone's name, mode, battery, last seen and location, and switching its mode. Nothing else.
- Use it with the Home Assistant integration: https://github.com/durkimat/phoneguard-ha

Adds one database table, so the companion cannot be rolled back to 0.19.0 afterwards. Checked: unit and protocol tests, including that a key reaches nothing else.
