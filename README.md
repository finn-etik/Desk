# DESK

A Field desktop for Android. Plug the phone into a monitor and DESK turns the
external display into a calm desktop: a thin bar, a search-first launcher, apps
in freeform windows, an empty body. No root; it installs like any other app.

This is **v0.1, the prototype**. Its main job is to test the platform limits
from the brief on a real Pixel and monitor. The PROBE section in settings
reports them as plain text.

![Light, launcher searching "ca"](docs/desk-light-search.png)
![Dark, desktop clock on, searching settings](docs/desk-dark.png)
![Right-click menu on a bar item, setup hints](docs/desk-menu.png)

*Rendered from the real composables with sample data (`./gradlew recordPaparazziDebug`).*

## What's in v0.1

| Surface | v0.1 |
|---|---|
| **Bar** | Bottom (or top). DESK key, pinned apps, then open apps in the order they opened, as uppercase names (or icons). Accent underline = active window, short ink line = open. Wi-Fi, volume, battery, date and clock. Every slot has a fixed width, so nothing shifts. |
| **Launcher** | Click DESK, press Ctrl+Space, or just start typing on the desktop. Search over apps and settings pages, then pinned, then A–Z. Arrows, Enter, Esc. |
| **Windows** | Apps open on the monitor with launch bounds from DESK: kit apps get their own shape (PAGE tall, TALLY/GATE/RELAY small, CAL wide); others a centred window, cascading. |
| **Desktop** | Field body with the kit's dot grid (or plain). Optional quiet clock. Setup hints only while something is missing. |
| **Theme** | System, light, dark, or a schedule (default dark 20:00–07:00). |
| **Right-click** | Desktop (wallpaper, clock, display settings), bar items (show, new window, pin, move, app info), launcher rows (pin, app info, uninstall), tray and clock. Long-press does the same on touch. |
| **Per-monitor pins** | Pins are saved per monitor. A new monitor starts with the phone's pins, then keeps its own. |
| **Phone home** | The same launcher on the phone (required, see below). |

Pulled forward from v0.2 because they cost little: right-click menus, per-app
window sizes, pins per monitor, tray readouts. Not started: notification panel,
now playing, GATE/CAL/LIST/notes integration.

## Setup on the phone

1. Install the APK (CI builds it, see below).
2. Open DESK settings, then **HOME APP: SET**. DESK becomes the phone's launcher.
3. **USAGE ACCESS: GRANT**, so the bar can show open apps.
4. **DESKTOP WINDOWS: OPEN**, and turn on the desktop / freeform window options
   in Developer options (their names change between Android versions).
5. Plug in the monitor.

Shortcuts on the monitor: type to search, Ctrl+Space launcher, Alt+1–9 pinned
apps, Ctrl+, settings, Esc closes, right-click everywhere. Meta should open the
launcher too if Android sends the all-apps key to the home app (to confirm).

## The open questions, as far as code can answer them

- **Phone home screen: needed.** Android starts the `SECONDARY_HOME` activity
  *of the default home app* on external displays. An app that isn't the phone's
  home app can't put its desktop on the monitor, so DESK ships a phone home
  screen: the same quiet launcher. To confirm on the Pixel with PROBE
  (`SECONDARY HOME OF HOME APP`).
- **Pixel's own taskbar on the monitor:** can't be known from code. DESK pads its
  layout by the system insets on the monitor and PROBE reports them per display
  (`system insets top/bottom`), so a nonzero value means the system bar is there.
  If it is, it can't be hidden from an app.
- **Running apps:** usage events give no window list and no display id. DESK
  counts an app as open from its first activity event until Android reports it
  destroyed (an event some builds hide; PROBE counts how many arrive). Apps used on
  the phone screen show up too. "Remove from bar" is the escape hatch.
- **Repo:** this repo, with the kit's `field/` module copied from Relay
  unchanged (`field/UPSTREAM` names the commit; `scripts/sync-field.sh`
  refreshes it). Moving DESK into Relay later is a folder move.
- **Name and bar position:** DESK, bottom. Both are one-line changes.

## Decisions to check

- **Accent.** The kit gives each app one signal colour and five are taken
  (orange, green, blue, red, amber). DESK uses a calm violet, `#6F5BFF`, defined
  once in `Theme.kt` (`DeskPalette.Accent`) and in `colors.xml` for the icon.
- **Dark palette.** The kit has no dark mode yet. DESK's dark values sit next to
  the light ones in `Theme.kt` (light = `FieldColors` exactly). Field's own
  components hard-code the light palette, so DESK draws its surfaces to the same
  spec (3 dp keys, 4 dp cards, 1.5 dp ink borders, monospace bold) in `Ui.kt`.
  Both belong upstream in `field/` once agreed.
- **minSdk 30** (the kit uses 26): secondary home needs 29, and desktop mode is
  only usable on recent Android anyway.

## What an app can't do (unchanged from the brief)

Draw title bars, move, resize or close other apps' windows, or replace Recents.
Launch bounds apply only when a window is created and only on a display in
freeform mode; an app that is already open comes to the front where it is.
Snapping and Meta shortcuts stay Android's.

## Code map

All code is in `app/src/main/java/dev/field/desk/`.

| File | What it does |
|---|---|
| `DeskActivity.kt` | The monitor desktop (`SECONDARY_HOME`): wiring, actions, shortcuts, running-app polling |
| `DesktopUi.kt` | Bar, desktop surface, layout with the launcher overlay |
| `LauncherUi.kt` | Search-first launcher shared by monitor and phone |
| `HomeActivity.kt` | The phone's home screen |
| `SettingsActivity.kt` | Setup, look, layouts per monitor, shortcuts, PROBE |
| `AllAppsActivity.kt` | All-apps (Meta) key trampoline |
| `Launch.kt` | Starting apps and settings on a display with launch bounds |
| `Apps.kt` | App list across profiles via LauncherApps, icons, settings entries |
| `System.kt` | Running-app tracker, tray state, displays, permissions |
| `Probe.kt` | The diagnostic report |
| `Logic.kt` | Plain logic, unit-tested: theme schedule, search ranking, A–Z, window sizes, running apps, display keys, pins |
| `Theme.kt`, `Ui.kt`, `Prefs.kt` | Palette, components and context menus, settings |

## Build

JDK 17 and the Android SDK, or let GitHub Actions build it (every push to
`main`; the APK is under the run's artifacts and on the `apks` branch, signed
with the kit's key when the same `FIELD_KEYSTORE_*` secrets as Relay are set).

```bash
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest        # logic tests + screenshots (build/reports/paparazzi)
./gradlew recordPaparazziDebug     # refresh app/src/test/snapshots
```

## License

Apache License 2.0, like the rest of the kit.
