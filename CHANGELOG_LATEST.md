### Big Calendar v1.8.19
- Fixed imported JSON calendars disappearing or failing to refresh after Viagara Launcher and cloud syncs while keeping them excluded from launcher export.
- Serialized local DataStore merges across Drive sync and Launcher sync via shared localSyncMutex and added auto-healing for missing predefined JSON calendars.
- Reactive combine flow in CalendarViewModel for JSON calendars and activities, consistent calendar/color matching, leap-day handling, and complete grid cache invalidation.
- Updated ARCHITECTURE.md and added unit tests for JSON calendar sync isolation and matching.
---
