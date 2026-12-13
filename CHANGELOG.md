# Changelog

Host and client are versioned and released separately. A client release works with the previous host and the
other way round, but some features need the newer side (noted below).

## v1.2.0-client-release

Android client 1.2.0 (versionCode 5). Pinch zoom and horizontal scroll need AirMouse Host 1.2.0 or newer; the
client warns after connecting to an older host.

### Touchpad
- Two-finger gestures: vertical and horizontal scroll (soft axis lock) or pinch zoom. Scroll has priority; pinch is chosen when the finger spread clearly beats the movement of the finger centre. A quiet two-finger tap is still a right click.
- Pinch zoom works like a laptop touchpad: continuous (Ctrl is held on the host for the whole pinch) instead of Ctrl +/- steps, with more reach per finger distance.
- Fixed: a second finger could never start a scroll or pinch once the first finger had moved the cursor (it was always treated as "click assist"). Click assist now only applies while the first finger is moving.
- The gyro pointer no longer offers a (useless) scroll/zoom sensitivity.

### Tips
- Swipeable popup cards with animated gesture diagrams (rounded rectangle = touchpad, circles = fingers, arrows and trails = movement): move and click, right click, drag and select, click while moving, scroll, sideways scroll, zoom, switching layouts, gyro button (tap / hold to re-centre) and sticky modifiers.
- Shown the first time you reach the working area after connecting: the cards must be swiped through and "I understand" appears on the last one. Open them again any time from the info bubble in the tools tray.

### Connection
- Stays connected while the phone is locked: a foreground service with a pinned notification (host name, UDP/TCP and latency, Open and Disconnect actions), a partial wake lock and a Wi-Fi lock. Stops by itself when the connection ends. Can be turned off in Settings, which also has a shortcut to the battery-optimisation exemption.
- Android 13+ asks for the notification permission once before the first connection.
- Warns when the host is older than 1.2.0.

### Top bar and layouts
- Bubble top bar: back/disconnect (left), layout name with status (middle), tools (right). Tools pops out round buttons with a staggered animation: tips, edit layout, settings, disconnect.
- Fixed: tray buttons next to the layout name were covered by the hidden name bubble and could not be tapped.
- The layout name opens the layout sheet; each layout has quick actions: edit (switch and enter edit mode) and delete.
- Edit mode: cancel (left) | add widget, widget properties, layout settings (middle) | Save (right). Layout settings is a sheet with large rows: rename, grid size, delete. No drop-down menus.
- Switch layouts by swiping sideways: three fingers anywhere, or two fingers outside the touchpad (can be turned off). Layouts keep your order.
- Layouts and settings are reachable without a connection (Layouts button on the connect screen).
- Grid columns/rows can be chosen when creating a layout and changed later; widgets that no longer fit are moved or shrunk.
- Space between widgets (0-8 dp, setting).
- New default Mouse layout (touchpad, X1/X2, LMB/MMB/RMB, keyboard and gyro widgets on their own row) and a new default Keyboard layout (function row, arrows, sticky modifiers, navigation, media keys, phone keyboard). Existing layouts are never overwritten; use Restore Default Layouts to get them.
- Widget properties panel rebuilt: Apply/Delete always visible, working layer "-" / "+" (they were invisible) with auto repeat.
- Rename is applied on Save and discarded with Cancel; back closes the property panel first.

### Look and feel
- New app icon (adaptive, with a monochrome layer for themed icons) and a custom outline icon set.
- Start screen: status labels removed, messages are toasts, scanning is shown on the Scan button.
- Animations: slide/fade screen transitions, layout switching slides in the swipe direction, bubbles pop and cross-fade between modes, property panel slides, press feedback on buttons, connect screen entrance.

### Keyboard
- The hidden keyboard buffer is wiped (and the IME restarted) when the keyboard is hidden or deselected, when the layout is switched, when a modifier is toggled, after a key combination and after Enter. Combos never leave text in the field.

### Refactoring
- `GridSnapLayout` split into EditController, ControlTouchRouter and LayoutSwipeDetector; `ControlActivity` split into ControlHeader, ControlEditorPanel and dialogs; `ControlEditManager` replaced.
- One shared Gson; KeyHandler tracks modifiers by id; control lookup by id.
- LayoutManager: atomic saves, corrupt file kept as `layouts_v2.corrupt.json`, sanitised grid sizes, synchronized.

## v1.2.0-host-release

AirMouse Host 1.2.0. Works with client 1.1.0; horizontal scroll and pinch zoom need client 1.2.0.

- Horizontal scroll: optional 5th counter in the motion packet (older clients simply do not send it).
- Pinch zoom like a laptop touchpad: `zoom_begin` / `zoom_end` hold Ctrl while the finger spread arrives as wheel deltas; Ctrl is released only after the buffered samples were played and when the session ends.
- The host reports its version to the client.
- Idle timeout 15 s -> 45 s so a locked phone whose heartbeat is delayed is not dropped.
- Single version source (`<Version>` in the csproj); the tray menu label reads it.

## v1.1.0-release

Host and client 1.1.0.


### Cursor smoothness (host + client)
- New motion pipeline: the phone sends timestamped touch samples (cumulative counters) over UDP; the host replays them through an adaptive jitter buffer on a 1 ms high-resolution timer. Automatic TCP fallback if UDP is blocked.
- Removed the old EMA + exponential catch-up filter and the `Task.Delay(6)` loop (really ~64 Hz on the default Windows timer).
- Distance is conserved (no loss at stroke end, no stale velocity into the next stroke).
- `TCP_NODELAY` on both ends; one ordered writer thread on the client instead of a coroutine per packet (no more reordered moves or button down/up).
- Client reads batched touch history, uses unbuffered dispatch, no 8 ms UI-thread polling; Wi-Fi low-latency lock while connected.
- Gyro mouse integrates with real time step (sensitivity no longer depends on sensor rate).
- Continuous high-resolution scrolling; optional natural/inverted direction.
- Optional pointer acceleration (off by default).

### Host (Windows)
- Tray: cursor smoothing profile (Low latency / Balanced / Smoothest), Start with Windows, click IP/PIN to copy, runtime-drawn icon with connection state, single-instance guard, clean shutdown.
- LAN discovery responder (UDP, same port); UDP session token.
- Fixed: unauthenticated sockets could send input while another session was active.
- Added PIN brute-force lockout (5 failures -> 30 s), 5 s auth timeout, TCP keep-alive, idle timeout for vanished phones.
- Held mouse buttons / keys are released when a session ends.
- Keyboard: PrintScreen VK fixed, extended-key flag for arrows/Home/End/Insert/Delete/Win, extra modifier aliases, atomic combos, batched text typing (Enter/Tab in text handled).
- Single-pass JSON parsing, no per-packet debug logging, SendInput batching.

### Client (Android)
- Themes: system/light/dark, 10 accent colours (Material 3 palettes), optional AMOLED black; all screens and on-screen controls follow the theme.
- Connect screen: auto-discovery chips, auto-filled single host, PIN field with show/hide and "Go" action, progress indicator, settings reachable before connecting.
- Control screen: full screen, keep screen on, latency/transport indicator, layout tabs as buttons, double-back to disconnect, system-gesture exclusion on the touchpad, haptic feedback, edit mode saves directly and asks only when there are unsaved changes.
- Settings: appearance, touchpad, control screen options, layouts import/export/restore.
- Socket reader now lives in `NetworkService` (survives activity recreation).
- Removed hard-coded purple/holo colours and `btn_modifier_selector.xml`.

### Dev
- `tests/MotionSim`: old-vs-new motion simulation. `tests/HostCompile`: headless host network smoke test.
- `IMPROVEMENT_PLAN.md`: analysis and plan. Android 1.1.0 (versionCode 4).

### Protocol note
Auth response gained `Token`, `UdpPort`, `HostName`; UDP motion/discovery/ping packets added. Old and new versions of host and client do not mix well, update both.
