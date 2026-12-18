# AirMouse & Keyboard: Remote Control System / Система дистанційного керування

An open-source client-server system that turns an Android smartphone into a customizable virtual mouse, keyboard and media controller for a Windows PC. Developed as a graduation (diploma) project.

Клієнт-серверна система, яка перетворює Android-смартфон на кастомізовану віртуальну мишу, клавіатуру та мультимедійний контролер для ПК на Windows. Розроблено в рамках дипломного проєкту.

## ⬇️ Downloads / Завантаження

| Component | Version | Download |
|---|---|---|
| Windows host (x64) | 1.3.0 | [AirMouse_Host_x64_v1.3.0.exe](https://github.com/LagencyUA/AirMouse/releases/download/v1.3.0-release/AirMouse_Host_x64_v1.3.0.exe) |
| Android client | 1.3.0 | [AirMouse_Client_v1.3.0.apk](https://github.com/LagencyUA/AirMouse/releases/download/v1.3.0-release/AirMouse_Client_v1.3.0.apk) |

All releases and the changelog: [Releases](https://github.com/LagencyUA/AirMouse/releases), [CHANGELOG.md](CHANGELOG.md).

---

## 🌍 Language / Мова
*   [🇬🇧 English](#english)
*   [🇺🇦 Українська](#українська)

---

## English

### Architecture
*   **Host (Windows):** tray application (**C# / .NET 10**, WinForms). Cursor and wheel motion arrive over **UDP** as timestamped samples and are replayed through an adaptive jitter buffer; buttons, keys and text arrive over **TCP** (JSON). Input is injected with the Windows `SendInput` API.
*   **Client (Android):** native **Kotlin** app with a dynamic layout engine (snap grid), touchpad gesture recognition and a foreground service that keeps the connection alive while the phone is locked.

### Features
*   Fully customizable layouts: touchpad, buttons, sticky modifiers, phone keyboard and gyro pointer on an adjustable grid.
*   Touchpad gestures: click, right click, drag, scroll (vertical and horizontal), native pinch zoom, layout switching. In-app tips explain every gesture.
*   Smooth cursor motion independent of Wi-Fi jitter; automatic TCP fallback when UDP is blocked.
*   Light / dark / AMOLED themes with accent colours; English and Ukrainian interface.
*   LAN discovery, PIN login, no cloud, no account.

### Quick start
1.  Run the host on the PC (allow **private networks** in the Windows Firewall prompt). Its tray menu shows the IP and PIN.
2.  Install the client on the phone (same Wi-Fi), pick the computer from the list, enter the PIN.

### Gestures

| Gesture | Action |
|---|---|
| 1 finger move / tap / hold, then move | cursor / left click / drag |
| 2 fingers tap | right click |
| 2 fingers up/down, left/right | scroll, horizontal scroll |
| 2 fingers pinch | zoom |
| 3 fingers sideways, or 2 fingers sideways outside the touchpad | previous / next layout |

### Build from source
```bash
git clone https://github.com/LagencyUA/AirMouse.git
```
*   **Host:** open `airmouse-server-wpf/AirMouse Host.slnx` in **Visual Studio**, set the configuration to **Release**, *Publish* to a **Folder** profile with **Self-contained** and **Produce single file** enabled. The version is set in `AirMouse Host.csproj` (`<Version>`).
*   **Client:** open `airmouse-client-android/` in **Android Studio**, let Gradle sync, then **Build → Generate APKs**. The version is set in `app/build.gradle.kts` (`versionCode`, `versionName`).

---

## Українська

### Архітектура
*   **Хост (Windows):** застосунок у треї (**C# / .NET 10**, WinForms). Рух курсора та колеса приходить по **UDP** у вигляді семплів із часовими мітками й відтворюється через адаптивний джитер-буфер; кнопки, клавіші та текст — по **TCP** (JSON). Введення емулюється через Windows `SendInput`.
*   **Клієнт (Android):** нативний застосунок на **Kotlin** з динамічним рушієм лейаутів (snap-сітка), розпізнаванням жестів тачпада та foreground-сервісом, що тримає з'єднання, поки телефон заблоковано.

### Можливості
*   Повністю кастомні лейаути: тачпад, кнопки, липкі модифікатори, клавіатура телефону та гіроскопічний вказівник на сітці зі змінним розміром.
*   Жести тачпада: клік, правий клік, перетягування, скрол (вертикальний і горизонтальний), pinch-зум, перемикання лейаутів. Підказки в застосунку пояснюють кожен жест.
*   Плавний рух курсора незалежно від джитера Wi-Fi; автоматичний перехід на TCP, якщо UDP заблоковано.
*   Світла / темна / AMOLED теми з акцентними кольорами; англійський та український інтерфейс.
*   Пошук хоста в локальній мережі, вхід за PIN, без хмари та акаунтів.

### Швидкий старт
1.  Запустіть хост на ПК (дозвольте **приватні мережі** у вікні брандмауера Windows). У меню в треї видно IP та PIN.
2.  Встановіть клієнт на телефон (та сама Wi-Fi мережа), оберіть комп'ютер зі списку та введіть PIN.

### Жести

| Жест | Дія |
|---|---|
| 1 палець: рух / тап / утримання і рух | курсор / лівий клік / перетягування |
| тап двома пальцями | правий клік |
| 2 пальці вгору-вниз, вліво-вправо | скрол, горизонтальний скрол |
| 2 пальці: pinch | зум |
| 3 пальці вбік, або 2 пальці вбік поза тачпадом | попередній / наступний лейаут |

### Збірка з джерел
```bash
git clone https://github.com/LagencyUA/AirMouse.git
```
*   **Хост:** відкрийте `airmouse-server-wpf/AirMouse Host.slnx` у **Visual Studio**, оберіть конфігурацію **Release**, *Publish* у профіль **Folder** з увімкненими **Self-contained** та **Produce single file**. Версія задається в `AirMouse Host.csproj` (`<Version>`).
*   **Клієнт:** відкрийте `airmouse-client-android/` в **Android Studio**, дочекайтеся синхронізації Gradle, потім **Build → Generate APKs**. Версія задається в `app/build.gradle.kts` (`versionCode`, `versionName`).

---

## 📜 License / Ліцензія

MIT License — see [LICENSE](LICENSE). / Ліцензія MIT — див. [LICENSE](LICENSE).
