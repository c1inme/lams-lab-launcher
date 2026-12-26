# Extending Lams Lab Launcher

This guide explains how to extend or customize the launcher without breaking its public-safe architecture (`com.lamslab.launcher`).

---

## 1. Implementing a Custom `RoadSource`

`HomeActivity` never reads road or speed-limit data from proprietary navigation apps. Instead, it reads exclusively through the neutral `RoadSource` interface (`src/com/lamslab/launcher/RoadSource.java`).

### Built-in Components
- **`RoadSource`** (interface): Exposes the current speed limit, current road name, list of upcoming alerts (`{type, distance, limit}`), and whether the source is currently active/valid.
- **`OsmRoadSource`**: Default implementation that queries OpenStreetMap (`maxspeed` and road name) with request throttling, local caching, and the generic User-Agent `LamsLabLauncher`. Can be toggled on/off in Settings.
- **`RoadAlerts`**: Defines the alert type enum plus helper methods (`distText`, `overLevel`, `pick`) for rendering and prioritizing upcoming alerts.

### Writing Your Own Source
1. Create a class in `src/com/lamslab/launcher/` implementing `RoadSource` (for example, an offline road database or a local tile/route provider).
2. Return `RoadAlerts` enum values for upcoming alerts and keep network/disk I/O off the UI thread.
3. Respect rate limits and caching so GPS ticks do not flood external APIs.
4. Register or select your `RoadSource` implementation where `OsmRoadSource` is instantiated (and expose a toggle in Settings if needed).

> **Steering-wheel keys:** Global hardware key capture is isolated in `KeyService` (`AccessibilityService` with `canRetrieveWindowContent=false`, filtering key events only). Do not add window-content scraping to `KeyService` or `RoadSource`.

---

## 2. Implementing a Custom `CloudClient`

In the public repository, `CloudClient` (`src/com/lamslab/launcher/CloudClient.java`) is an intentional no-op extension point:
- No hardcoded server `BASE` URL, no endpoints, and no network calls.
- `CloudClient.connected()` always returns `false`.
- Settings rows that depend on a backend (device pairing, OTA updates, remote OBD upload, remote vehicle reports, add-on downloads) stay hidden while `connected()` is `false`.

Features that work locally — `GeminiClient` (with the user's own API key from Settings), Nominatim geocoding, local dashcam capture, USB/folder photo albums, local OBD logs, and OSM trip maps — continue working without any server.

### Connecting Your Own Backend
1. Implement your own `BASE` URL (preferably configurable in Settings rather than hardcoded) and HTTP transport inside `CloudClient`.
2. Return `true` from `CloudClient.connected()` once the device has a valid session/token.
3. Implement the stubbed methods (pairing, OTA check, telemetry/report upload) against your server's API.
4. Never commit server tokens, credentials, or private domains into git — run `tools/check-public.sh` before publishing.

---

## 3. Adding or Editing a Car Profile JSON (`CarProfile`)

Vehicle-specific parameters and OBD-II/UDS signal definitions live in JSON files under `assets/cars/` (e.g. `assets/cars/kia-seltos-2021.json`), parsed and validated by `CarProfile` (`src/com/lamslab/launcher/CarProfile.java`).

### Structure (Schema v1)

```json
{
  "schema": 1,
  "id": "my-car-2024",
  "name": "My Car 2024 (2.0L, 6AT)",
  "version": "2026.01.01-1",
  "car": {
    "tank_l": 50,
    "rpm_max": 7000,
    "rpm_warn": 5500,
    "redline_rpm": 6500,
    "engine_l": 1.999,
    "ve": 0.85,
    "dte_k": 1.10,
    "gear_ratios": [150.0, 92.0, 60.0, 44.0, 33.0, 25.0]
  },
  "engines": [
    { "name": "2.0", "l": 1.999 }
  ],
  "requests": {
    "body": { "hdr": "770", "cmd": "22BC03", "period_ms": 1000 }
  },
  "signals": {
    "door_fl": { "req": "body", "byte": 4, "mask": "0x20", "type": "bool" }
  }
}
```

- **`car`**: Physical vehicle constants (tank capacity in liters, RPM thresholds, displacement, volumetric efficiency, DTE calibration factor, gear ratios).
- **`requests`**: Named OBD-II/UDS read queries with CAN header (`hdr`), hex command (`cmd`), polling cadence (`period_ms`, optional `period_moving_ms` / `period_nofix_ms`), and flags (`stopped_only`, `payload_prefix`, `strip_nonhex`).
- **`signals`**: Maps logical signal names (`door_fl`, `handbrake`, `belt_driver`, `turn_left`, `head_low`, etc.) to a request, 0-based `byte` offset after the DID response header, bit `mask`, and decoding `type` (`bool`, `nonzero`, `raw`, etc.; optional `match`: `"all"` or `"none"`).

### Validation & Safety
- **Read-only only:** Every OBD command must be read-only and pass `ObdParse` allowlist rules.
- Validate your JSON after building classes (this same check runs automatically during `./build.sh`):

```bash
java -cp build/full/classes com.lamslab.launcher.CarProfile assets/cars/my-car-2024.json
```

- If you derive signals from OBDb or another open dataset, preserve its license and document it in `NOTICE`.

---

## 4. Customizing Co-Pilot Scripts (`assets/copilot.json`)

The voice co-pilot (`CoPilot`, `src/com/lamslab/launcher/CoPilot.java`) evaluates rules loaded from `assets/copilot.json`.

### Rule Format

```json
{
  "id": "fatigue_90",
  "when": {
    "driveMinMin": 90,
    "speedMin": 20
  },
  "prio": 2,
  "cooldownSec": 2400,
  "say": [
    "Lái {min} phút rồi đó {who}, mình nghỉ chút, duỗi chân nha.",
    "{who} ơi, {min} phút rồi, tấp vào nghỉ cho đỡ mỏi nha."
  ]
}
```

- **`id`**: Unique rule identifier (used for cooldown tracking).
- **`when`**: Condition object. All specified conditions must match. Common keys:
  - Speed & road: `speedMin`, `speedMax`, `limitMin`, `overLimitBy`, `overLimitMax`, `upcoming` (e.g. `SPEED`, `RES_IN`, `RES_OUT`, `NO_PASS`, `RAILWAY`, `TUNNEL`, `TOLL`, `LIGHT`, `SLOW`, `REST_AREA`), `distMin`, `distMax`, `trend` (`accel`, `decel`, `notDecel`).
  - Driving & time: `driveMinMin`, `jamMin`, `night`, `hourIn` (`[startHour, endHour]`), `brakeHard`, `harshNow`, `harshMin`, `parked`.
  - OBD & vehicle (`hasObd: true`): `turn` (`L`, `R`, `anyOn`), `turnOnSecMin`, `hazard`, `coolantMin`/`coolantMax`, `atfMin`/`atfMax`, `oilTempMin`, `fuelPctMax`, `rangeKmMax`, `battVMax`, `battSocMax`, `tireMinBarMax`, `tireDiffBarMin`, `tireMaxCMin`, `handbrake`, `doorOpen`, `sunroof`, `gearMax`, `gearR`.
  - Riders & environment: `crew` (`alone`, `family`, `guest`), `kid` (`true`/`false`), `riderUnknown`, `weather` (`rain`, `heavy`, `storm`, `fog`), `tempOutMin`/`tempOutMax`.
- **`prio`**: Priority (`1` = highest / urgent safety alert, `4` = casual tip).
- **`cooldownSec`**: Minimum seconds before the same rule can speak again.
- **`say`**: Array of candidate utterances; one is chosen at random. Supported placeholders include `{who}`, `{kid}`, `{speed}`, `{limit}`, `{next}`, `{dist}`, `{min}`, `{temp}`, `{fuel}`, `{volt}`, `{atf}`, `{gear}`, `{tire}`, `{soc}`, `{oil}`, `{cyl}`.

Keep scripts free of hardcoded personal names — always use `{who}` and `{kid}` so display names come from user settings.

---

## 5. Changing Rider Names & Avatars

### Rider Roles & Display Names
Default roles are generic:
- Driver: `"bác tài"`
- Wife / co-driver: `"vợ"`
- Kids: `"bé"` (`"bé lớn"`, `"bé nhỏ"`)
- Guest: `"khách"`

Users set their preferred display names inside **Settings** on the device. Do not hardcode personal names in Java or XML.

### Avatars & Visual Assets
- **`AvatarPick`** (`src/com/lamslab/launcher/AvatarPick.java`) selects an avatar group based on who is on board (`family`, `dadkids`, `momkids`, `couple`, driver, mom) with a deterministic fallback chain and anti-flicker cooldown (`MIN_SWITCH_INTERVAL_MS`).
- **`AvatarView`** renders the selected image with crossfade (`CROSSFADE_MS`).
- Bundled public defaults use neutral drawables: `av_default_1..3` (avatars), `fx_bg_1..3` / `frame01..03` (frames/effects), `res/raw/loader.jpg` (static loader), `car_demo` / `car_side` (demo vehicle), and `lamslab_logo`.
- To use personal photos on your own head unit, load them from a local folder, USB drive, or album setting on the device — never commit personal photos into the repository.

---

## 6. Adding Holidays & Family Days (`FamilyDays` & `HolidayTheme`)

Personal anniversaries and birthdays are loaded from `assets/family_days.json` by `FamilyDays` (`src/com/lamslab/launcher/FamilyDays.java`). If the file is empty or missing, the feature stays silently disabled (`FamilyDays.EMPTY`).

### `assets/family_days.json` Entry Format

```json
[
  {
    "id": "example_birthday",
    "day": 15,
    "month": 6,
    "year": 2000,
    "kind": "birthday",
    "who": "driver",
    "image": "",
    "wishes": [
      "Chúc mừng sinh nhật {who}!"
    ]
  }
]
```

- **`day` / `month` / `year`**: Calendar date (`year` is optional or used to calculate anniversary/age).
- **`kind`**: `"birthday"` (maps to `HolidayTheme.BIRTHDAY`) or `"wedding"` (maps to `HolidayTheme.WEDDING`).
- **`who`**: Role identifier (`driver`, `wife`, `kid`, `couple`).
- **`image`**: Optional local image filename; leave empty to use the default theme graphic.
- **`wishes`**: List of greeting strings shown/spoken on that day.

### Adding a New Holiday Theme
To add a new seasonal or public holiday (e.g. Lunar New Year, Mid-Autumn Festival, Christmas):
1. Add a theme constant and date matching logic in `HolidayTheme`.
2. Provide neutral vector/drawable assets (no personal photos or EXIF metadata).
3. Run `tools/check-public.sh` to verify no personal dates, names, or EXIF data slipped in.
