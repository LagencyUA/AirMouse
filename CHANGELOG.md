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

### Client (Android)
- Themes: system/light/dark, 10 accent colours (Material 3 palettes), optional AMOLED black; all screens and on-screen controls follow the theme.
- Connect screen: auto-discovery chips, auto-filled single host, PIN field with show/hide and "Go" action, progress indicator, settings reachable before connecting.
- Control screen: full screen, keep screen on, latency/transport indicator, layout tabs as buttons, double-back to disconnect, system-gesture exclusion on the touchpad, haptic feedback, edit mode saves directly and asks only when there are unsaved changes.
- Settings: appearance, touchpad, control screen options, layouts import/export/restore.
- Socket reader now lives in `NetworkService` (survives activity recreation).
- Removed hard-coded purple/holo colours and `btn_modifier_selector.xml`.

### Dev
- `tests/MotionSim`: old-vs-new motion simulation. `tests/HostCompile`: headless host network smoke test.
- `IMPROVEMENT_PLAN.md`: analysis and plan. Version bumped to 1.1.0 (versionCode 4).

### Protocol note
Auth response gained `Token`, `UdpPort`, `HostName`; UDP motion/discovery/ping packets added. Old and new versions of host and client do not mix well, update both.
