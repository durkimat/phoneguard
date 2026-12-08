"""Constants for the Phone Guard companion integration."""

from datetime import timedelta

DOMAIN = "phoneguard_companion"
MANUFACTURER = "Phone Guard"

CONF_ADDRESS = "address"
CONF_ACCESS_KEY = "access_key"

SCAN_INTERVAL = timedelta(seconds=60)
MAX_BACKOFF = timedelta(minutes=15)

FOLLOW_TIMETABLE = "Follow timetable"
