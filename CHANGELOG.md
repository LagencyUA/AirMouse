# Changelog

Host and client have their own version numbers, but 1.3.0 is released as one: both sides changed together.
Older releases are listed below by side.

## v1.3.0-release

AirMouse Host 1.3.0 and Android client 1.3.0 (versionCode 6), released together.

**Update both sides.** The new encrypted login is not understood by older versions: a 1.3.0 phone cannot log in to a
1.2.x host (the app says so), and a 1.2.x phone is refused by a 1.3.0 host unless you allow old apps in the tray menu
(Settings > "Allow old (unencrypted) apps", off by default).

### Highlights
- **Encrypted login.** The PIN is never sent over the network, and the keyboard traffic is encrypted.
- **Key combination widget** with left/right modifiers and a safety list on the host (no Ctrl+Alt+Del, Alt+F4, Win+L ...).
- **Gyro pointer** switches off when it should, optional smoothing, optional background mode.
- **Smoother pointer** in the first moments after a pause.
- New graphite icon (app, program and tray), redesigned settings, Windows 11 style tray menu.

### Security
- Login protocol 2: ephemeral ECDH (P-256) keys from both sides plus a key stretched from the PIN (PBKDF2, 10 000 rounds) prove that both know the PIN without sending it, not even hashed. Someone who only watches the traffic cannot test PIN guesses offline. A wrong PIN is still counted: 5 tries lock the address out for 30 s. The phone also learns that it talks to the real host (only a host that knows the PIN can produce the encrypted answer).
- After the login the TCP channel (typed text, key presses, system messages) is AES-256-GCM encrypted, one key per direction, implicit message counter.
- Not covered: mouse motion (UDP) is still not encrypted, it carries no secret except the session token. The login protects against listening and offline guessing, but it is not a full password-authenticated key exchange: someone who can actively sit between phone and PC and has a long time can still try guesses against a static PIN, so keep the PIN rotating (the default).
- Key combinations are checked on the host (`KeyComboPolicy`): at most 4 keys, no key twice, and combinations that close, lock or restart the PC are refused whatever the app or a layout file sends: Ctrl+Alt+Del, Alt+F4, Win+L, Win+R, Ctrl+Shift+Win+B (restart graphics driver), Ctrl+Win+F4. A combination that contains a blocked one is blocked too (Ctrl+Alt+Shift+Del); this also covers sticky modifiers + key.

### Android client - new
- Settings > Gyro pointer > "Keep running in the background" (off by default). When on, the pointer keeps following the phone after you leave the app or lock the screen, until you tap the Gyro widget again. It needs "Stay connected when the screen is off" (the connection service); some phones still pause the gyroscope for background apps.
- Tips: the gyro card now shows tap = on, tap again = off.
- Gyro smoothing: a "Smoothing" slider (0 = off, 1-10) in the Gyro widget properties. It is an adaptive filter: while the phone is almost still the pointer is heavily smoothed (hand tremor and sensor noise disappear, you can place the pointer precisely), the faster you turn the phone the more the filter opens, so flicks stay responsive. Measured on a simulated signal: level 5 removes about 60 % of tremor and noise and delays a fast flick by about 35 ms, level 10 removes about 85 % and delays it by about 55 ms. Layouts saved before 1.3.0 read as 0 (off).
- New widget action "Key combination" (button properties): pick up to 3 modifiers and one key (letters, digits, function, arrow and special keys, media keys). Tap a modifier chip again to switch between any, left and right (Ctrl, Shift, Alt, Win), so Right Ctrl + Right Shift works; the main key is optional, so modifier-only combinations such as Right Ctrl + Right Shift (typical layout switch) are possible. It is sent once when you tap, not again when you lift your finger. The editor shows the combination, disables further modifiers at 3 and refuses to save a blocked or incomplete combination with an explanation. The app applies the same rules as the host, so a blocked combination does not even leave the phone.
- New app icon (adaptive, themed and status bar versions): a minimal mouse with two signal arcs, identical to the host icon, in graphite (dark charcoal tile, silver mouse, tonal grey arcs). The first design (blue-violet to cyan) is kept: `python tools/icons/make_icons.py --theme violet`, or the generated files in `tools/icons/themes/violet/`. All icons come from one description in `tools/icons/make_icons.py`.
- Settings redesigned: every group (Appearance, Language, Touchpad, Control screen, Gyro pointer, Connection, Layouts) is now a rounded card with a round icon and a title in normal case instead of a small all-caps label on a flat list. Nothing was removed or moved between groups.
- Encrypted login with AirMouse Host 1.3.0 (see Security). The app tells you when a host is too old to use it.

### Android client - fixes
- Choppy pointer for the first moments after a pause: while the control screen is open the phone now sends a tiny "still here" sample every 40 ms when you are not touching anything (about 1 KB/s, nothing while the screen is off or the app is in the background). It keeps the Wi-Fi radios of the phone and the PC from falling asleep between strokes, which delayed and bunched up the first packets of the next stroke. Needs AirMouse Host 1.3.0 (older hosts treat it as a movement-free sample, which is harmless).
- Gyro pointer: it kept moving the cursor when it should not. It now switches off by itself when the layout is switched, the settings or the tips are opened, edit mode is entered, a layout without a gyro widget is loaded, and when you leave the app (home, lock, another app).
- Gyro pointer: the Gyro widget did not look active when you came back to the app (the widget was re-created while the pointer was still running). The widget now always shows the real state.
- Gyro pointer: a cancelled touch (for example a two-finger layout swipe starting on the Gyro widget) toggled the pointer. Only a clean tap (one finger, no movement) toggles it now.
- Gyro pointer: the long-press "re-centre" is removed. A gyroscope only measures rotation speed and has no centre, so re-centring only dropped one sensor sample and the pointer kept moving. To reposition the phone, switch the pointer off, move the phone and switch it on again (tap, tap). A long press now simply toggles like a tap.
- Two-finger (and three-finger) layout swipe could trigger widgets: a finger landing on a button pressed it before the swipe was recognised and the cancel turned that into a click. The press of a button is now held back for a few milliseconds (32 ms, up to 90 ms while two fingers are down outside the touchpad) and thrown away when the touch turns out to be a layout swipe; quick taps and two buttons pressed together still go through, in order. Touchpad, keyboard and gyro widgets are not delayed. The delay exists only while "Swipe to switch layouts" is on.
- Text that was cut off:
  - Segmented buttons (theme, language, "Add to mine / Replace mine", "Keep mine / Use this", preview "Imported / Current") ended with "..." in Ukrainian ("Додати до м...", "Використа...", "Українськ..."). Every segment is now as wide as its text needs, may use two lines and has less side padding.
  - Tip cards: a long text (Ukrainian "Switch layouts") was cut at the bottom of the card. Cards scroll when needed and the card height adapts to the screen.
  - Widget labels: a label longer than two lines was cut. It now shrinks (8-14 sp) to fit the widget and only ends with an ellipsis as a last resort.
  - Layout name bubble: with a long layout name the status text and the arrow were pushed out of the bubble. The name now takes the ellipsis.
- Widget properties: the hint "Label (empty = automatic)" was drawn over the automatic label while the field was empty and not focused (the field had two hints). The automatic label is now shown as helper text under the field.
- Android Studio warning: `GestureDiagramView` no longer uses the deprecated `scaledDensity` (text size is converted with `TypedValue.applyDimension`).
- Gesture diagram labels are fitted to the diagram (shrink, then ellipsis) so long translations are never cut off.

### Host - new
- Encrypted login (protocol 2). The PIN is no longer sent over the network, not even hashed: phone and host exchange ephemeral ECDH (P-256) keys and prove they know the PIN through a key derived from the PIN and the shared secret, so someone who only watches the traffic cannot test PIN guesses offline. A wrong PIN is still counted and locks the address out for 30 s after 5 tries. After the login the TCP channel (keyboard text, key presses, system messages) is AES-256-GCM encrypted with a key per direction, so typed text is no longer readable on the network. Mouse motion (UDP) is still not encrypted, it carries no secret except the session token.
- Key combinations are limited and checked on the host (`KeyComboPolicy`): at most 4 keys, no key twice, and combinations that close, lock or restart the PC are refused whatever the app or a layout file sends: Ctrl+Alt+Del, Alt+F4, Win+L, Win+R, Ctrl+Shift+Win+B (restart graphics driver) and Ctrl+Win+F4. A combination that contains a blocked one is blocked too (Ctrl+Alt+Shift+Del). This also covers sticky modifiers + key.
- Windows 11 style for the tray menu (Windows 11 22H2 or newer, classic look elsewhere): rounded corners, a blurred background, Segoe Fluent icons on the main items, rounded hover highlight, all texts and icons on one aligned column, light or dark following the system (also when it changes while the host runs).
  - Tray menu > Settings > "Menu background": **Acrylic (live)** (default; Windows shows it only with transparency effects on and power saving off, otherwise a flat colour), **Blurred snapshot** (the menu blurs and tints a picture of the screen behind it, works everywhere) or **Solid colour**, and the opacity (30-100 %). Applies at once. Stored as `MenuBackdrop` and `MenuOpacity` in `%AppData%\AirMouseHost\settings.json`.
  - Tray menu > Settings > "Windows 11 style" turns the whole style off (applies at the next start); holding Shift while the host starts gives the classic menu once; if anything fails the classic menu is used.
- Phones with AirMouse 1.2.x (plain text PIN) are refused with a message that tells them to update the app. Tray menu > Settings > "Allow old (unencrypted) apps" lets them log in again (off by default, asks for confirmation).
- New program and tray icon, the same drawing as the Android app (graphite: dark charcoal tile, silver mouse, tonal grey arcs). The tray icon has a dot: grey = waiting for a phone, green = a phone is connected (the old icon was drawn at runtime with a different mouse). The exe now has an icon too. If an icon file cannot be loaded the old drawn icon is used.

### Host - fixes
- Choppy pointer for the first moments (up to a few seconds) after the pointer was not used for a while. What the host does about it:
  - The clock estimate between phone and PC (a 3 s sliding minimum) was forgotten during a pause, and the first packets after it are often late because the Wi-Fi radios sleep, so the timeline started wrong and slid back afterwards. The last good offset (plus the drift two crystals can have) now stands in until real data is back.
  - "Still here" samples from the phone (same position, new time) are accepted: they keep the clock estimate and the path warm but never count as jitter, so they cannot inflate the jitter buffer (checked in a simulation: delay stays at its normal 11 ms instead of growing).
  - Optional motion log (tray menu > Settings > "Motion log (for troubleshooting)", one CSV line per second: arrival gaps, clock steps, stalls, jitter buffer) to see what really happens if it is still choppy.

### Known limitations
- The Windows 11 tray style was tested on one machine. Acrylic needs transparency effects on and power saving off in Windows, otherwise use "Blurred snapshot" or "Solid colour".
- The gyro "keep running in the background" option depends on the phone: some Android versions and makers pause the sensor for background apps.
- The two-finger layout swipe delays the press of a button by about 32 ms while "Swipe to switch layouts" is on (turn the swipe off for instant buttons).
- Verified by test programs (`tests/`): encrypted login between host and app code, key combination rules in both languages, motion pipeline simulations. Not covered: the UI of both apps, real Wi-Fi, sensors.

## v1.2.0-client-release

Android client 1.2.0 (versionCode 5). Pinch zoom and horizontal scroll need AirMouse Host 1.2.0 or newer; the
client warns after connecting to an older host.

### Touchpad
- Two-finger gestures: vertical and horizontal scroll (soft axis lock) or pinch zoom. Scroll has priority; pinch is chosen when the finger spread clearly beats the movement of the finger centre. A quiet two-finger tap is still a right click.
- Pinch zoom works like a laptop touchpad: the finger spread is sent as a continuous value and the host turns it into a real two-finger touch gesture (native, smooth zoom in every app) instead of Ctrl + wheel or Ctrl +/-.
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
- Bubble top bar: back/disconnect (left), layout name with status (middle), tools (right). Tools pops out round buttons with a staggered animation: tips, edit layout, settings.
- Fixed: tray buttons next to the layout name were covered by the hidden name bubble and could not be tapped.
- The layout name opens the layout sheet; each layout has quick actions: edit (switch and enter edit mode) and delete.
- Edit mode: cancel (left) | add widget, widget properties, layout settings (middle) | Save (right). Layout settings is a sheet with large rows: rename, grid size, delete. No drop-down menus.
- Switch layouts by swiping sideways: two fingers on empty space or outside the touchpad, three fingers anywhere (some phones use three fingers for screenshots), or swipe the layout name bubble itself (with a slide animation). Switching loops around. Can be turned off. Layouts keep your order.
- Fixed: the two-finger layout swipe only worked when a finger had landed on a widget; it now also works on empty space.
- Layouts and settings are reachable without a connection (Layouts button on the connect screen).
- Grid columns/rows can be chosen when creating a layout and changed later; widgets that no longer fit are moved or shrunk.
- Space between widgets (0-8 dp, setting).
- New default Mouse layout (touchpad, X1/X2, LMB/MMB/RMB, keyboard and gyro widgets on their own row) and a new default Keyboard layout (function row, arrows, sticky modifiers, navigation, media keys, phone keyboard). Existing layouts are never overwritten; use Restore Default Layouts to get them.
- Widget properties rebuilt: parameters in separate cards (widget, action, sensitivity, position and size, layer), sliders and switches, precise position/size steppers, Apply/Delete always visible, working layer "-" / "+" (they were invisible). The panel can be resized by dragging its handle and expanded to full screen.
- Export and import of layouts: choose which layouts to export (all by default); import with a selection, a preview, and a choice between adding to your layouts or replacing them. The layout name is the key: when a name already exists you choose Keep mine or Use this (with a current/imported preview).
- Rename is applied on Save and discarded with Cancel; back closes the property panel first.

### Language
- English (default) and Ukrainian. The app follows the phone's language on first start; Settings > Language offers Auto / English / Ukrainian. Adding a language needs only a values-xx folder and one list entry.

### Look and feel
- Version and a GitHub link on the first screen and in Settings.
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
- Native pinch zoom: a synthetic touch device is created at startup and real two-finger frames are injected (`InjectSyntheticPointerInput`, both contacts per call, physical pixels, clamped to the monitor, increasing dwTime / PerformanceCount). The finger spread from the phone moves both fingers symmetrically around the cursor. `zoom_begin` / `zoom_end` start and end the gesture, the end only after the buffered samples were played. Windows without the API (older than 10 1809) fall back to Ctrl + wheel.
- The host is Per-Monitor-V2 DPI aware.
- Fixed a possible lock-order deadlock in the zoom code.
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
