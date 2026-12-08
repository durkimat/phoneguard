"""Constants for the Phone Guard companion integration."""

from datetime import timedelta

DOMAIN = "phoneguard_companion"
MANUFACTURER = "Phone Guard"

CONF_ADDRESS = "address"
CONF_ACCESS_KEY = "access_key"

SCAN_INTERVAL = timedelta(seconds=60)
TRACKING_SCAN_INTERVAL = timedelta(seconds=15)  # used while any phone is waiting or tracking
MAX_BACKOFF = timedelta(minutes=15)

TRACK_NOW_MINUTES = 5
STOP_TRACKING_MINUTES = 0
TRACKING_STATES = ("off", "waiting", "tracking", "stopping")

MAX_MESSAGE_LENGTH = 200
NETWORK_STATES = ("wifi", "mobile", "none")
RINGER_STATES = ("normal", "vibrate", "silent")

FOLLOW_TIMETABLE = "Follow timetable"
