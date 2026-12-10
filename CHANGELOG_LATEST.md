### Big Calendar v1.8.22
- Added a dedicated Viagara Launcher section inside SyncSettingsScreen with installation status, sync toggle, manual sync button, and option to automatically sync new launcher-imported activities with Google Calendar.
- Implemented persistent queue for launcher-imported items awaiting Google Calendar insertion across ViewModel and GoogleCalendarSyncWorker, reusing shared GoogleCalendarService event builder.
- Updated ARCHITECTURE.md and added unit test coverage for remote launcher item detection.
---
