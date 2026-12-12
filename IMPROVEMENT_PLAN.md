# AirMouse – structured improvement plan

Raw ideas from the request, sorted into work packages. Status is updated at the end of the work.

## 0. Architecture as found

```
Android client                                         Windows host (WPF/WinForms tray)
─────────────────────────────                          ─────────────────────────────────
MousePadHandler ─ Handler.postDelayed(8 ms)            TcpServer (1 session, line-based JSON)
   └ gson ×3 ─ coroutine per packet ─ Dispatchers.IO      └ InputService  (JSON parsed 2×, try/catch fallback)
      └ PrintWriter.println ─────── TCP :5000 ────────►        └ MouseHandler: EMA ─► Task.Delay(6) loop ─► SendInput
```

Packets are `{"Type":"input","Action":"mouse_move","Payload":"{\"DX\":3,\"DY\":-1}"}` – JSON inside a JSON string.

## 1. Why the cursor is choppy (root causes, by impact)

| # | Where | Problem |
|---|-------|---------|
| H1 | host | `Task.Delay(6)` runs on the default 15.6 ms Windows timer → the "6 ms" loop really fires ~64 Hz, unevenly. |
| H2 | host | Two low-pass filters stacked (speed-dependent EMA, then exponential catch-up). `Move()` returns early on 0/0, so the EMA never decays: distance is lost at the end of a stroke and stale velocity leaks into the next one. |
| H3 | both | No `TCP_NODELAY` → Nagle + delayed-ACK stalls of 40 ms+ that arrive as bursts. |
| C1 | client | Movement is flushed by `Handler.postDelayed(8 ms)` on the UI thread: not aligned with touch delivery, jitters with UI load; a second runnable is posted after two-finger release (double loop). |
| C2 | client | Every packet = new coroutine → `withContext(IO)` → thread pool. Writes can reorder (moves *and* button down/up) and each move is serialised 3× with Gson. |
| C3 | client | Batched touch history is ignored, no unbuffered dispatch, Wi-Fi power-save adds 10–100 ms jitter. |
| C4 | client | Gyro adds raw angular velocity per sample without dt → sensitivity depends on sensor rate. |

## 2. New motion pipeline (the "different approach")

Stop shipping *deltas at arbitrary times* and let the host re-time them. Ship the **trajectory with timestamps** and play it back through a small jitter buffer.

* Client: every touch sample (incl. batched history) → `(client time, cumulative X, Y, scroll)` fixed-point counters.
* Transport: **UDP** motion channel (26 B packets, no head-of-line blocking, loss/reordering tolerant because values are cumulative). TCP stays for auth, buttons, keys, text. Automatic TCP fallback if UDP is blocked.
* Host: clock-offset estimator (sliding minimum) maps client time → host time; **playout thread** on a 1 ms high-resolution waitable timer samples the path at `now − D`, linearly interpolated, sub-pixel carry, one `SendInput` per tick. `D` adapts to measured jitter (profiles: Low latency / Balanced / Smooth).
* Result: distance-conserving, no double filtering, cursor moves at a steady rate regardless of network/UI jitter.

## 3. Work packages

**A. Host (C#)**
1. `MotionPlayer` + `ClockSync` + `HighResTimer` (new), replaces `MouseHandler` smoothing.
2. `UdpServer`: discovery, hello/token, motion, ping/pong.
3. `TcpServer`: `NoDelay`, keep-alive, auth timeout, watchdog for dead peers, race fixes.
4. `InputService`: single-pass JSON, no per-packet logging; `KeyMapper`: extended-key flags, scan codes, PrintScreen VK fix, atomic combos, batched text.
5. Tray: smoothing profile, start-with-Windows, real icon with connection state.

**B. Client network (Kotlin)**
1. `NetworkService`: one ordered writer thread, `TCP_NODELAY`, UDP `MotionChannel`, Wi-Fi low-latency lock, ping/RTT, discovery.
2. `MousePadHandler`: event-driven (no polling), history samples, `requestUnbufferedDispatch`, optional acceleration, smoothed scroll.
3. `GyroMouseHandler`: dt-based integration, same pipeline.

**C. Client UI/UX (Kotlin/XML)**
1. Theme system: System/Light/Dark (+AMOLED), 10 accent colours (generated Material 3 tonal palettes), applied to every screen incl. control buttons (no more hard-coded purple / holo blue).
2. Connect screen: host auto-discovery chips, status card, last host remembered.
3. Control screen: immersive + keep-screen-on, layout tabs as chips, double-back to disconnect, gesture-exclusion on the pad, haptics, latency indicator, edit mode saves/discards only when dirty.
4. Settings: appearance, behaviour (haptics, scroll direction, acceleration), layouts import/export.

## 4. Out of scope / not changed
Layout file format (`layouts_v2.json`), control types, key names, PIN auth flow and the main set of features stay compatible.

## 5. Status after implementation

| Package | State |
|---|---|
| A. Host: MotionPlayer/ClockSync/HighResTimer/MotionIngress, UdpServer, TcpServer hardening, InputService, KeyMapper, tray | done, host logic compiled and smoke-tested on Linux (see below) |
| B. Client network + touch + gyro | done, **not compiled** (no Android SDK available while working) |
| C. Client UI: themes, accents, AMOLED, connect/control/settings screens | done, **not compiled**; XML validated, view-binding ids cross-checked |

### Verification that was possible
* `tests/MotionSim` – deterministic simulation of finger → Wi-Fi → host → cursor, old pipeline vs. new (30 random runs per row).
  Typical result (600 px/s, 120 Hz touch, 60 Hz display, clean Wi-Fi): frame-to-frame variation 0.27 → 0.05–0.07, cursor lag 34 → 14–16 ms, distance lost at stroke end 26 px → 0.
  With 60 Hz touch / 144 Hz display: 1.16 → 0.13. Bad Wi-Fi (12–37 ms spikes, 1 % loss) stays at 0.04–0.19.
* `tests/HostCompile` – headless run of the real TcpServer/UdpServer: discovery, wrong PIN, rogue unauthenticated socket, second device refused, UDP token check, ping/pong, disconnect.
* Not verified: WinForms tray (`TrayApp.cs`, `TrayIcons.cs`, `Program.cs`) and everything under `airmouse-client-android` – please build both once and report compile errors, they should be small.

### Bugs found and fixed on the way
* Host accepted input from *unauthenticated* sockets while another session was active.
* No PIN rate limit; no idle/dead-peer detection (a phone that vanished blocked the host until TCP gave up); held buttons/keys stayed pressed after a drop.
* PrintScreen mapped to VK_ATTN; arrows/Home/End/Insert/Delete lacked the extended-key flag; key combos and typed text were many separate SendInput calls.
* Second runnable after two-finger release (double polling loop) and unordered writes on the client.
