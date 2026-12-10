### Big Calendar v1.8.20
- Fixed sidebar getting stuck open and freezing UI interactions after returning from recent apps due to cancelled drag state and desynchronized drawer/ViewModel state.
- Replaced vertical-intercepting drawer drag with horizontal drag handling, explicit onDragCancel/finally resets, lifecycle pause/stop/resume cleanup, and synchronized scrim dismissal.
---
