### Big Calendar v1.8.18
- Implemented real background Google Calendar and Drive sync in GoogleCalendarSyncWorker and unified manual sync.
- Fixed recurring event ID parsing (RecurrenceIdParser), RRULE handling, leap-year Feb 29 recurrence, and BYDAY weekly intervals.
- Preserved local activity metadata during Google Calendar sync, stopped deleting Google events on local completion, and added HTTP 410 incremental sync fallback.
- Hardened Drive sync concurrency, atomic Proto DataStore updates, timestamped deletion conflict resolution, and encryption password retention on decryption errors.
- Added full trash/completed metadata preservation, fixed ViewModel collector leaks, NotificationWorker trigger timing, DatePicker UTC offset, and updated ARCHITECTURE.md.
---
