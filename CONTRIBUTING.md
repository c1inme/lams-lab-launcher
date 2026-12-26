# Contributing to Lams Lab Launcher

Thanks for your interest in contributing! Please keep these ground rules in mind before opening a pull request.

## Ground Rules

1. **Read-only OBD-II.** The launcher reads vehicle data; it must never write to the vehicle, change coding, run actuator tests, or flash ECUs. Any new OBD command must pass the `ObdParse` allowlist, with a clear justification and a unit test.
2. **No Gradle / no external build dependencies.** Everything builds with `./build.sh` using standard Android SDK CLI tools (`aapt`, `javac`, `d8`/`dx`, `zipalign`, `apksigner`). Target Java 8 syntax and `minSdk 21`.
3. **No secrets, private servers, or proprietary hooks.**
   - Never commit API keys, tokens, keystores, `.env` files, or private server URLs.
   - Never add hooks, accessibility scrapers, or reverse-engineered readers targeting proprietary navigation apps. Road data must go through the neutral `RoadSource` interface (default: `OsmRoadSource`).
4. **Car-safe UI.** Design for landscape head-unit screens (e.g. 1920x720) with large touch targets (at least 48dp), high contrast, and minimal distraction while driving.
5. **Privacy first.** Never commit personal names, family dates, home/work coordinates, Bluetooth MAC addresses, VINs, license plates, or personal photos.

## Build, Test, and Pre-Publish Check

```bash
export ANDROID_HOME=/path/to/android-sdk
./build.sh
```

Run the unit tests:

```bash
test/run-obd-test.sh
test/run-engine-test.sh
```

Run the leak check before committing or sharing an APK:

```bash
PRIVATE_PATTERNS=/path/to/your-private-patterns.txt tools/check-public.sh
tools/check-public.sh LamsLabLauncher.apk
```

## Adding a Car Profile or Extension

See [docs/EXTENDING.md](docs/EXTENDING.md) for instructions on:

- Implementing a custom `RoadSource` or `CloudClient`
- Creating and validating a car profile JSON (`assets/cars/`)
- Customizing Co-pilot rules (`assets/copilot.json`)
- Configuring rider names, avatars, and family/holiday dates (`assets/family_days.json`)

When contributing a car profile, please note the vehicle make, model year, engine, OBD adapter used, and which signals you verified on a real vehicle. If signal definitions come from another project (such as OBDb), preserve their license and update `NOTICE`.

## Reporting Issues

Include your head unit / Android AI box model, Android version, root status, OBD adapter model, car model/year, and steps to reproduce. Sanitize any logs or screenshots to remove personal identifiers (VIN, plates, GPS coordinates, MAC addresses) before posting.
