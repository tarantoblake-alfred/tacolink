# TacoLink

A truck computer for a 2009 Toyota Tacoma 4.0L V6 4WD (1GR-FE, A750F automatic), built to run on an Android 13 head unit.
It reads the truck through a USB OBD adapter, keeps running in the background while CarPlay is on screen, and speaks up when
something needs attention.

## What it does (version 0.1)

| Page | What's on it |
|---|---|
| **Dash** | Voltage, coolant and transmission fluid dials (yellow, then red when out of range); your truck with wheels rolling at real speed; fuel trim, fuel range, engine load and an overall health box with a green/yellow/red dot |
| **Health** | Trouble codes (current, pending, permanent), early warnings from live data, and "What do I do now?" for each: likely causes, whether it's safe to drive, first steps, the part to ask for, nearest parts store. Also emissions readiness, on-board test results (Mode 06), clearing codes |
| **Service** | Your 45-item maintenance list. Each item goes GOOD (green) → OK (yellow, coming due) → SERVICE (red) by miles and time, due items rise to the top, and a dismissible pop-up appears on the Dash. Log work as done now or done earlier (date and/or mileage), log water crossings with a date, view and edit history |
| **Fuel** | Instant, trip and tank MPG, trip cost, fuel burned idling, fill-up log that calibrates the MPG estimate |
| **Diag** | Every reading the engine computer offers, live, next to its normal range for the 1GR-FE, with anything unusual flagged and moved to the top; on-board tests (Mode 06), freeze frame, readiness, and a saved snapshot |
| **Settings** | Connection (USB / Bluetooth / Wi-Fi / Demo), tire size, conditions, voice, data export, Toyota data capture |

### Early warnings (before a check engine light)
- **Fuel trims**: idle vs cruise and bank 1 vs bank 2 patterns, to tell a vacuum leak from a dirty MAF from fuel delivery. It also flags drift from your truck's own learned normal.
- **Thermostat**: slow warm-up or cool highway temps (comes before P0128).
- **Misfires per cylinder**: from the engine computer's own counters (Mode 06), before P030x sets.
- **Catalyst margin**: how close the converter test is to failing, plus downstream O2 behavior (comes before P0420/P0430).
- **Pending codes**: announced the moment they appear.
- **Charging system**: low or high running voltage, and weak battery at key-on.
- **Transmission and coolant heat.**
- **Rough idle, catalyst overheating, and air filter restriction**: the restriction check uses full-throttle airflow compared with normal, corrected for altitude.
- **Fuel economy drop**: a tank well below your usual.

## Hardware

- **OBD adapter (USB, recommended):** OBDLink EX (~$60) or Vgate vLinker FS USB (~$31). Both use FTDI chips, which the app drives directly.
  - Route the cable from the OBD port (under the dash, left of the steering column) to one of the head unit's USB leads. A USB extension may help.
  - Bluetooth adapters often can't be used by apps on these head units: the unit's Bluetooth is usually reserved for its phone module.
  - Wi-Fi adapters can conflict with wireless CarPlay.
- **Later (phase 4):** an ESP32 sensor hub with a motion sensor (pitch, roll and driveline vibration), Bluetooth tire-pressure caps and a real oil pressure sender.

## Building the install file (APK)

Option A, GitHub (easiest for ongoing updates):
1. Put this folder in a GitHub repository.
2. The included workflow (`.github/workflows/build.yml`) builds `TacoLink.apk` on every push.
3. Download the APK from the repository's **Releases** page.

Option B, Android Studio:
1. Open this folder in Android Studio.
2. Choose **Build › Build APK(s)**.
3. The APK is at `app/build/outputs/apk/`.

Builds are signed with the included `app/tacolink.keystore`, so every new version installs as an update and keeps your data.

## Installing on the head unit
1. Copy `TacoLink.apk` to a USB stick and plug it into the head unit.
2. Open the head unit's file manager, tap the APK, and allow "install unknown apps" for the file manager when asked.
3. Open TacoLink. Enter your odometer, keep "Add the work I just did" ticked, and choose Demo mode if the adapter hasn't arrived.
4. When the adapter is plugged in, Android asks whether to open TacoLink for this USB device. Tick "always" and tap OK.
5. In Settings, tap **Grant permissions** and **Test voice**.

## Things to verify on the truck
- **Transmission temperature** uses community-sourced Toyota codes for 2006-2009 2nd gens (request `21D9`; bytes E-F are the pan, G-H the converter outlet). Check that the reading tracks sensibly. If it doesn't, run **Settings › Capture Toyota data** and share the file from `Download/TacoLink`; it lists everything the engine, transmission and ABS computers report. The same capture is how per-wheel speeds (for true wheel-slip) will be added.
- **Odometer**: the truck doesn't report it over OBD, so the app counts true miles from the tire-corrected speed. Because your tires are bigger, the dash odometer reads about 7% low and will fall behind the app's count.

## Safety
The app only reads data, with one exception: **Clear codes**, which asks for confirmation first. It never writes to the engine, transmission or ABS computers. Detailed screens are best used parked; while driving, rely on the Dash page and the spoken alerts.

## Code layout
- `app/src/main/java/com/tacolink/core/`: plain Java with no Android dependencies, so it can be tested anywhere.
  - `obd/`: ELM327/STN protocol, CAN (ISO-TP) reassembly, standard PIDs, trouble codes, Mode 06, Toyota enhanced data.
  - `vehicle/`: truck profile, tire correction, gear and 4LO estimation.
  - `service/`: your maintenance list, the GOOD/OK/SERVICE planner and past-work estimates.
  - `analysis/`: health rules, learned baselines, trouble-code knowledge, fuel economy, towing advisor.
  - `engine/`: the polling loop that ties it all together, plus the question answering.
  - `sim/`: a simulated Tacoma, used for Demo mode and tests.
- `app/src/main/java/com/tacolink/app/`: the Android side: USB, Bluetooth and Wi-Fi drivers, background service, SQLite, text-to-speech, and the screens.
- `coretest/`: self-test runner (79 checks, including simulated drives with injected faults).

## Roadmap
- **Phase 2:** verify Toyota transmission data on the truck; spoken answers for more questions.
- **Phase 3:** voice control of music and navigation using apps installed on the head unit (Spotify, Waze, Google Maps); a home-screen widget.
- **Phase 4:** ESP32 sensor hub (pitch, roll, vibration trend for wheel bearings, U-joints and the driveline), Bluetooth TPMS, oil pressure.
- **Optional:** an AI explanation mode over the phone hotspot, which reads live data plus the repair manual.

## Dash colours
| Dial | Yellow | Red |
|---|---|---|
| Voltage (engine running) | below 13.3 or above 14.8 V | below 13.0 or above 15.0 V |
| Coolant | 221°F | 230°F |
| Transmission fluid | 210°F | 230°F |

Health dot: green when nothing is found, yellow for one minor issue, red for any serious issue or two or more issues. Low fuel doesn't count.

## Look
Dark "backcountry" dash: near-black panels with hairline borders, warm cream text, olive accents and sage line icons (Tabler).
Numbers and headings use Crimson Pro Bold Italic; labels use tracked Barlow capitals. The truck sits in a mountain and pine-forest
scene with dirt that scrolls as the wheels roll. Fonts are bundled (SIL Open Font License), so it looks the same offline.

## Service statuses
- **GOOD**: more than 20% of the interval left.
- **OK**: within 20% of the interval, capped at 1,000 miles or 30 days (e.g. an oil change turns yellow at 4,000 miles or 5 months).
- **SERVICE**: due or overdue.
- **NOT LOGGED**: no record yet; listed at the bottom until you log when it was last done.

When only the date or only the mileage of past work is known, the other is estimated at about 12,000 miles a year.
The automatic transmission fluid interval is 30,000 mi / 3 years when "Dirt or dusty roads" or "Towing" is on in Settings, otherwise 60,000 mi / 6 years.
The Dash pop-up lists items that are OK or SERVICE; closing it hides it until another item comes due.

## Voice and speed warning
- Every new issue is spoken once, when it appears, then only listed on screen. It's spoken again only if it gets worse,
  or if it returns after being gone for a while (2 minutes for the speed warning, 30 minutes for anything else).
- Default voice: an offline British English voice (male where installed), slightly slower and lower. Pick another in Settings.
  "Call me Sir" phrasing can be turned off.
- Speed warning: on by default at 99 mph true speed, the Q rating of the Toyo Open Country C/T LT285/75R16. Can be set lower.

## Home screen and auto-open
TacoLink can be the head unit's home screen, so it is what you see on startup and whenever you press Home.
1. Settings → **Home screen and startup** → **Make TacoLink the home screen**, pick TacoLink, choose **Always** (or press Home and pick TacoLink → Always).
2. Tap **Allow opening on wake** and turn TacoLink on, so it also comes up when the unit wakes from sleep.
Other apps (CarPlay, music, maps) are on the **Apps** tab. Long-press an app to pin it to the top. To undo, pick the old launcher in Android Settings → Apps → Default apps → Home app.


## Swiping, clearing warnings, modification log
- Swipe left or right anywhere on a page to move between pages; the left bar still works. Short or diagonal drags are ignored.
- Health page → tap a warning → **Clear this warning** (works for Watch, Warning and Critical items). If it keeps being detected, it stays off the Dash and isn't spoken again; it's listed under **Cleared before, still present**. If it gets worse than when you cleared it, it alerts again. **Turn alerts back on** undoes it.
- Service → **Mods** tab: log upgrades and installs (what, date, miles, optional notes and cost); tap one to edit or delete. Service History shows maintenance only.
- Service item added: **Grease JBA UCAs**, every 3,500 mi or 6 months (46 items total).

## Fuel level and range
The 2009 Tacoma doesn't report fuel level through standard OBD, so TacoLink reads it from the gauge cluster (Toyota request 21 29 on module 7C0, liters left; seen on 2007-2011 Tacomas in OBDb scans). The reading is smoothed over ~2 minutes so sloshing doesn't make it jump. If the cluster doesn't answer, the level is counted down from your last full fill-up instead (shown as "est."). Range = level × 21.1 gal × this tank's MPG (or the last tank's, or ~16 mpg until there's data).

## Brake and wheel-bearing watch, drive log
- **Brake and wheel-bearing watch** (ABS module 7B0, OBDb community requests, each verified on the truck before trusted): 21 03 wheel speeds → unsteady/dropping-out wheel (bearing, ABS sensor, tone ring), a tire turning faster/slower than its learned normal (low pressure), ABS kicking in on gentle stops; 21 1F → parking brake on while driving; 21 1D → brake fluid low. Hard stops are counted from the speedometer.
- **Drive log:** every drive (engine start → off) is saved: miles, time, MPG, cost, max coolant/trans temps, idle time, hard stops, anything that came up. Fuel → Drive log.

## Dash truck look and headlights
- Settings → **Dash truck**: **Open Bed** or **Bed Cap On**. Remembered between drives.
- The truck's lights come on by themselves with your headlights. **Teach headlights** (parked, TacoLink connected: lights off → on → off → on) reads the truck's own computers over the OBD adapter and finds the bit that follows the light switch, then keeps polling it. The first run spends a minute or two learning which data blocks the truck answers (remembered after that). It also checks everything the head unit lets apps see, for units that report their illumination wire. If neither works it offers **sunset to sunrise** (New Jersey). The Headlights line in Settings shows what TacoLink is following, live.
- Only the rim and inner sidewall of each wheel turns, so the art is shown exactly as drawn.

## Edit from your computer
Settings → **Edit from your computer** shows an address like `http://192.168.1.23:8080` and a 4-digit PIN. With the head unit on your home Wi-Fi, open that address on any computer or phone on the same network to add, edit and delete mods, log service (searchable checklist) and water crossings. Changes save straight into TacoLink. Only reachable on the local network; five wrong PINs lock it for a minute; **New PIN** changes it.

The address shown is the head unit's connection to your Wi-Fi (other addresses, such as the hotspot wireless CarPlay uses, are listed separately). **Test it** checks the page from the head unit itself, and **Last visit** shows whether your computer's request reached the truck at all, which separates a head-unit problem from a router one (guest networks and "AP/client isolation" block devices from reaching each other).
