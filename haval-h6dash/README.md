# H6 Dash: developer notes

The tour, features and install guide are in the **[main README](../README.md)**. This page is for
working on the app.

<img src="docs/screenshots/drive.png" alt="H6 Dash Drive page" width="100%">

## Build, sign, install

```bash
JAVA_HOME=<jdk17> ANDROID_HOME=<sdk> ./gradlew assembleRelease
zipalign -f -p 4 app/build/outputs/apk/release/app-release-unsigned.apk aligned.apk
apksigner sign --key ../keys/platform.pk8 --cert ../keys/platform.x509.pem --out H6Dash.apk aligned.apk
adb -s <car-ip>:5555 install -r H6Dash.apk
adb -s <car-ip>:5555 shell am start -n com.haval.h6dash/.MainActivity --ei tab 18
```

The platform key files live in `../keys/` and are kept out of git. For a new version, raise
`versionCode` in `app/build.gradle`; the version name follows it.

- `deploy.sh <car-ip> [--prebuilt]`: build (or use `H6Dash.apk`), install, launch, and check it
  installed as the system user (uid 1000).
- `tools/car.sh go`: a full car visit (find the unit, back up, install, record); see `CAR-VISIT.md`.
- `tools/release.sh`: publish `H6Dash.apk` as GitHub release `h6dash-<versionCode>` for the in-car
  updater. Run the tests first. This is the author's; the left-hand-drive version is published with
  `C:\h6tools\scripts\publish-lhd.ps1`.

Launch options: `--ez demo true|false` (demo data), `--ei tab N` (open on a page).

## Tests

```bash
cd tools/render-test && mvn -o test -Dout.dir=/path/to/shots
```

158 tests, about 15 minutes; run one suite at a time (they share `target/`). `RenderTest` renders
every page as `demo-N`, `nocar-N`, `night-N`, `live-*` and `stress-*` PNGs; the screenshots in
`docs/screenshots/` come from `demo-N` and `night-N`. `WriteGuardTest` fails the build if anything
outside `Controls.java` writes to the car, a system setting or a shell.

## Pages

| Tab | Page | Section | | Tab | Page | Opened from |
|---|---|---|---|---|---|---|
| 18 | Home | Home | | 22 | Map and speed limit updates | Connections |
| 0 | Overview | Drive | | 15 | Road watch | Extra features |
| 1 | Trips, with every drive | Drive | | 17 | Auto climate (recirculation) | Extra features |
| 13 | Fuel | Drive | | 14 | Trail log | Extra features |
| 2 | Off-road | Drive | | 20 | Guide | Extra features |
| 6 | Performance (once the OBD plug has worked) | Drive | | 8 | Tilt and tyre set-up | Extra features |
| 3 | Climate | Comfort | | 21 | Song on the driver's screen, screen test | Extra features |
| 7 | Cabin | Comfort | | 5 | All data | Extra features |
| 19 | Sound | Comfort | | 10 | Test | Extra features |
| 12 | Health | Car | | 4 | Car settings list | Extra features |
| 9 | Automations | Car | | | | |
| 11 | Settings | Car | | | | |
| 16 | Connections | Car | | | | |
| 23 | Extra features | Car | | | | |

The sections are `SECTIONS` in `DashView`, the pages opened from another page are `DETAILS`. A feature that's off until
switched on in Extra features has its key in `Features`.

## Code map

| Area | Files |
|---|---|
| Car link (read) | `CarBridge` (android.car), `AptivBridge` (vendor API), `CameraBridge`, `ThemeBridge`, `Car` (the snapshot all pages draw from), `Backoff` |
| Writes | `Controls` (the only allow-list), `PopupGuard` |
| Screen | `MainActivity`, `DashView` (header, rail, sections), `Draw`, `Pal`, `H6Dialog`, `*Page` |
| Background | `AutoService`, `Auto`, `ClimateAuto`, `ParkState`, `Logbook`, `TyreWatch`, `RoadWatch`, `TrailLog`, `TrackRecorder` |
| Extras | `Obd` / `Elm` (dongle, read-only), `CarSound` (the amplifier's tuning, sent through `Controls`), `SoundFx` (Android's effects), `PhoneShare`, `Updater`, `L` (logging gate), `DriveLog`, `SignalRecorder` |

More: [docs/TECHNICAL.md](docs/TECHNICAL.md) (where every value comes from), `RESEARCH.md`
(related projects), `concepts/` (the design concepts).
