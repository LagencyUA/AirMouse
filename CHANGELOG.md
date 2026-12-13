# Changelog

## 1.1.0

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

### Client (Android) - touchpad
- Two-finger gestures: vertical + horizontal scroll (soft axis lock) or pinch zoom. Scroll has priority; pinch is chosen only when the finger spread clearly beats the movement of the finger centre. A quiet two-finger tap is still a right click.
- Pinch zoom works like a laptop touchpad: Ctrl is held on the host for the whole pinch and the spread streams in as fine wheel deltas through the jitter buffer (continuous zoom instead of Ctrl +/- steps). Ctrl is released only after the buffered samples were played and on session end.
- Host protocol: optional horizontal-wheel counter in the motion packet (older hosts ignore it), `mouse_hscroll`, `zoom_begin` / `zoom_end` actions.
- The gyro pointer no longer offers a (useless) scroll/zoom sensitivity.

### Client (Android) - layouts and top bar
- Bubble top bar: three floating bubbles instead of a crowded bar - back/disconnect (left), layout name with status (middle), tools (right). Tools pops out a tray of round buttons (edit layout, settings, disconnect) with a staggered animation.
- Layout name opens the layout sheet; every layout has quick actions: edit (switch + enter edit mode) and delete.
- Edit mode: cancel (left) | one pill with add widget, widget properties (lights up when a widget is selected), layout settings (middle) | Save (right). Layout settings is a sheet with large rows: rename, grid size, delete. No drop-down menus.
- Switch layouts by swiping sideways: three fingers anywhere, or two fingers outside the touchpad (can be turned off in settings). Layouts keep your order (no longer alphabetical).
- Layouts and settings are reachable without a connection ("Layouts (no connection needed)" on the connect screen); nothing is sent while offline.
- Grid columns/rows can be chosen when creating a layout and changed later (layout options > Grid size); widgets that no longer fit are moved or shrunk.
- Space between widgets (0-8 dp, setting).
- Custom icon set that says what each button does; tooltips on the top bar buttons.
- Widget properties panel rebuilt: Apply/Delete always visible, layer stepper with working "-" / "+" (they were invisible), auto repeat.
- Rename is applied on Save and discarded with Cancel; back closes the property panel first.

### Client (Android) - look and feel
- New app icon (adaptive, with a monochrome layer for themed icons).
- Start screen: status labels removed, messages are toasts; scanning is shown on the Scan button.
- Animations: slide/fade screen transitions, layout switching slides in the swipe direction, bubbles pop and cross-fade between modes, property panel slides, press feedback on buttons, connect screen entrance.

### Client (Android) - keyboard
- The hidden keyboard buffer is wiped (and the IME restarted) when the keyboard is hidden or deselected, when the layout is switched, when a modifier is toggled, after a key combination and after Enter. Combos never leave text in the field; combo mode uses a no-suggestions input type.

### Client (Android) - refactoring and fixes
- `GridSnapLayout` split into EditController, ControlTouchRouter, LayoutSwipeDetector; `ControlActivity` split into ControlHeader, ControlEditorPanel, dialogs; `ControlEditManager` replaced.
- One shared Gson; KeyHandler tracks modifiers by id (mutable data classes were hashed) and sends payloads directly; control lookup by id.
- LayoutManager: atomic saves, corrupt file kept as `layouts_v2.corrupt.json`, sanitised grid sizes on load/import, synchronized.

### Client (Android)
- Themes: system/light/dark, 10 accent colours (Material 3 palettes), optional AMOLED black; all screens and on-screen controls follow the theme.
- Connect screen: auto-discovery chips, auto-filled single host, PIN field with show/hide and "Go" action, progress indicator, settings reachable before connecting.
- Control screen: full screen, keep screen on, latency/transport indicator, layout tabs as buttons, double-back to disconnect, system-gesture exclusion on the touchpad, haptic feedback, edit mode saves directly and asks only when there are unsaved changes.
- Settings: appearance, touchpad, control screen options, layouts import/export/restore.
- Socket reader now lives in `NetworkService` (survives activity recreation).
- Removed hard-coded purple/holo colours and `btn_modifier_selector.xml`.

### Dev
- `tests/MotionSim`: old-vs-new motion simulation. `tests/HostCompile`: headless host network smoke test.
- `IMPROVEMENT_PLAN.md`: analysis and plan. Versions: Android 1.1.0 (versionCode 4), host 1.1.0 (single `<Version>` in the csproj, shown in the tray menu).

### Protocol note
Auth response gained `Token`, `UdpPort`, `HostName`; UDP motion/discovery/ping packets added. Old and new versions of host and client do not mix well, update both.
