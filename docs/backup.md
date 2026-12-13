# Backup and restore

The phone saves what exists only on it to the parent's companion: contacts the child added, texts, the call log, alarms, speed dial,
look and other choices, learned words, radio favourites and calendar events kept only on the phone. Parent contacts, rules and parent
calendars already come from the companion and are not repeated.

Not included: picture messages, photos, videos, music, ringtone files and WhatsApp.

## Using it

On the parent page: the phone, Phone, Backup, **Set up backup**. Write down the recovery code; it is shown once. One code covers all
the family's phones. The phone backs up once a day on Wi-Fi, or at "Back up now".

To restore, enter the code and choose a backup, which may come from another phone (a replaced or wiped one). Missing contacts, texts,
calls, events and alarms are added back; the look and choices go back to how they were.

## Who can read it

The phone encrypts each backup to the family's public key. The private key is stored locked with the recovery code, which never leaves
the parent's browser, so the companion cannot open a backup and the parent page has no way to show one. Restoring hands the key to one
phone, sealed so that only it can use it. Someone who has both the code and control of the companion could decrypt a backup.

## Limits

- Lose the code and the backups cannot be restored; make a new code (old backups are deleted).
- Kept per phone: the newest five, and one a week for five weeks. Something deleted on the phone stays in older backups until they age out.
- Forgetting a phone does not delete its backups; delete them on the Backup page.
- A backup is at most 4 MB after compression; beyond that the oldest texts are left out.
- Restored texts are kept and shown by Phone Guard itself; they are not written into Android's own message store.
