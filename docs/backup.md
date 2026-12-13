# Backup and restore

The phone saves what exists only on it to the parent's companion: contacts the child added, texts, the call log, alarms, speed dial,
look and other choices, learned words, radio favourites and calendar events kept only on the phone. Parent contacts, rules and parent
calendars already come from the companion and are not repeated.

Not included: picture messages, photos, videos, music, ringtone files and WhatsApp.

## Using it

On the parent page: the phone, Phone, Backup, tick **Back up this phone every day**. There is no code to keep. The phone backs up once a
day on Wi-Fi, or at "Back up now".

To restore, choose a backup, which may come from another phone (a replaced or wiped one). Missing contacts, texts, calls, events and
alarms are added back; the look and choices go back to how they were.

## Who can read it

The phone encrypts each backup to a key pair that the family's companion makes and keeps. The parent page has no way to show a backup,
and the private key only leaves the companion sealed to the phone that is restoring. Because the companion holds both the backups and the
key, someone who controls the Cloudflare account (or the parent's sign-in, by restoring to a phone) can get at what is in them.
The owner chose this over a recovery code to write down.

## Limits

- Kept per phone: the newest five, and one a week for five weeks. Something deleted on the phone stays in older backups until they age out.
- Forgetting a phone does not delete its backups; delete them on the Backup page.
- A backup is at most 4 MB after compression; beyond that the oldest texts are left out.
- Restored texts are kept and shown by Phone Guard itself; they are not written into Android's own message store.
