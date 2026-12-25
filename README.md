# Rasto

A native Android app to follow aircraft live, keep track of your flights and search for trips between two cities. It works without an account or a server: the phone asks open data sources directly, and your own keys add schedules, gates and fares.

The app is available in English and European Portuguese and follows the phone's language. On Android 13 and later, **Android Settings › Apps › Rasto › Language** offers the choice.

> **An independent project.** Rasto is not affiliated with any flight tracker, airline or data provider. It is not meant for air navigation: positions, times and the turbulence estimate can be late, incomplete or wrong.

<p align="center">
  <img src="docs/screenshots/map.png" width="200" alt="Live aircraft over London with the flight panel open above the tabs">
  <img src="docs/screenshots/trips.png" width="200" alt="Trips: a saved flight as a ticket, with its countdown">
  <img src="docs/screenshots/search.png" width="200" alt="Search: from, to, dates and the airlines that fly the route">
</p>

## Features

- **Live map**: aircraft moving in real time, with rain radar, official turbulence warnings, the night side of the Earth, and filters by altitude, airline and type.
- **Real liveries**: airliners drawn as their own model in the colours of the airline that flies them.
- **Aircraft and airports**: altitude, speed, route and altitude profile of each aircraft; observed weather, delays in the United States, flight boards and direct destinations of each airport.
- **Trip search**: pick cities and dates and see seats on sale, direct flights on the day, the airlines that fly the route and connections with one stop.
- **Your flights**: countdown, terminal, gate, baggage belt, delays, weather at both ends, notes and booking code.
- **Turbulence**: an estimate along the route up to 15 days ahead, computed on the phone from the forecast wind.
- **Seats**: the typical cabin of each aircraft type with your seat marked.
- **Where is my plane**: finds the aircraft of your flight and what it flew before.
- **Alerts**: notifications about cancellations, delays, gates and terminals.
- **Logbook** shows your flight history and totals after each trip.

The [user guide](docs/user-guide.md) explains each feature and where to find it.

## Install

1. Download `rasto.apk` from the [latest release](https://github.com/ricardodacp/rasto/releases/latest) and open it on a phone with Android 8.0 or later. If Android asks for permission to install from the app that opened the APK, grant it for this install. `rasto-x86_64.apk` is for emulators and Chromebooks.
2. Open **Rasto** and move the map, or tap **Search** in the bottom bar to look for a trip.
3. To add schedules, gates or fares, open **Data sources** and add your keys ([how to get them](docs/user-guide.md#data-sources-and-keys)).

## Data sources

| Data | Source | Key |
| --- | --- | --- |
| Live positions | [adsb.lol](https://adsb.lol/), [adsb.fi](https://adsb.fi/); [OpenSky](https://opensky-network.org/) for large areas and trails | No |
| Route by callsign, aircraft details | [adsbdb](https://www.adsbdb.com/) | No |
| Airlines on each route | [Virtual Radar Server standing data](https://github.com/vradarserver/standing-data), bundled | No |
| Airports and time zones | [OurAirports](https://ourairports.com/), [mwgg/Airports](https://github.com/mwgg/Airports), bundled | No |
| Observed weather, turbulence warnings | [NOAA Aviation Weather Center](https://aviationweather.gov/) | No |
| Forecast wind | [Open-Meteo](https://open-meteo.com/) | No |
| Delays in the United States | [FAA NAS Status](https://nasstatus.faa.gov/) | No |
| Rain | [RainViewer](https://www.rainviewer.com/) | No |
| Aircraft models and liveries | [FlightGear](https://www.flightgear.org/), bundled | No |
| Map | [OpenFreeMap](https://openfreemap.org/), with data from OpenStreetMap | No |
| Schedules, gates, punctuality | [AeroDataBox](https://rapid.aerodatabox.com/) through RapidAPI | Yours |
| Fares and seats on sale | [Duffel](https://duffel.com/) | Yours |

Each service has its own terms. AeroDataBox's free plan is for personal use only, and OpenSky, Open-Meteo and RainViewer set their own conditions, so check them before any commercial use.

## Permissions

| Permission | Used for |
| --- | --- |
| Internet, network state | Asking the data sources and loading the map |
| Notifications | Alerts about your flights, asked for when you turn them on |

The app does not ask for your location.

## Privacy

- There is no account, no analytics and no advertising.
- Flights, notes and keys stay on the phone and out of Android's backup. Keys are encrypted with the Android Keystore and only sent to their own service.
- Each data source receives what it needs to answer, such as the area of the map or a flight number.

## Tech stack

- Kotlin, Jetpack Compose and MapLibre (min SDK 26, target SDK 37), with OkHttp, kotlinx.serialization and WorkManager.
- Gradle with the Android Gradle Plugin; JUnit 4, Robolectric and Roborazzi for tests; ktfmt through Spotless; Android Lint with warnings as errors.
- GitHub Actions for CI (format, tests, lint, build, secret scan), release-please for versions and the changelog, and a local script for signed releases ([ADR 0002](docs/adr/0002-sign-releases-locally.md)).

## Project structure

```text
app/
  build.gradle.kts             version, SDK levels, signing and dependencies
  src/main/
    AndroidManifest.xml        permissions and activity
    java/pt/rasto/app/         app code: ui/, data/ and domain/ (see docs/architecture.md)
    res/values*/               strings (English in values/, Portuguese in values-pt/)
    res/xml/                   language list and backup rules
    assets/                    bundled airports, cities, airlines, routes and aircraft images
  src/test/                    unit, screen and translation tests
docs/                          user guide, architecture, ADRs and screenshots
tools/build_data.py            builds the bundled data from open sources
tools/build_liveries.py        draws the aircraft images from FlightGear's models
release.sh                     builds, checks and publishes a signed release
```

## Building and testing

Install JDK 17 or later and the Android SDK with platform 37.2, set `ANDROID_HOME` (or create `local.properties` with `sdk.dir=/path/to/the/sdk`) and run the same checks as CI:

```sh
./gradlew spotlessCheck :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The APKs end up in `app/build/outputs/apk/debug/`: `app-arm64-v8a-debug.apk` for phones and `app-x86_64-debug.apk` for the emulator. [CONTRIBUTING.md](CONTRIBUTING.md) covers signing with your own key, translations and the release process.

## Documentation

- [User guide](docs/user-guide.md): every feature, where to find it and how to set it up.
- [Architecture](docs/architecture.md): how the code is organised and where data lives.
- [Architecture decision records](docs/adr/): why the project is built the way it is.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for building, branches, commit messages, translations and releases, and [SECURITY.md](SECURITY.md) to report a vulnerability privately.

## License

[GNU General Public License v3.0 or later](LICENSE). The bundled time zones come from [mwgg/Airports](LICENSES/mwgg-airports-MIT.txt), under the MIT License; the airports from OurAirports are in the public domain, and the airlines and routes from Virtual Radar Server are CC0. The aircraft images are rendered from [FlightGear](docs/aircraft-images.md#source-and-licence)'s models, under the [GNU General Public License, version 2](LICENSES/flightgear-GPL-2.0.txt). Airline names, logos and liveries belong to their owners.
