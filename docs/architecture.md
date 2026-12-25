# Architecture

Rasto is a single-module Android app (`app/`) written in Kotlin with Jetpack Compose and MapLibre. It has no server: the phone talks to each data source directly ([ADR 0003](adr/0003-open-data-and-the-users-own-keys.md)). The code lives under `pt.rasto.app` in three packages that depend only downwards:

```text
ui/      screens, map and AppModel       ──▶ data/, domain/
data/    one client per source, storage  ──▶ domain/
domain/  pure calculations, no Android
```

## Main pieces

| File | Role |
| --- | --- |
| `App.kt` | `RastoApp` and `Core`: the clients and the store shared by the interface and the background checks |
| `MainActivity.kt` | The activity that hosts the Compose interface |
| `Watch.kt` | The WorkManager job that checks upcoming flights and notifies about changes |
| `Strings.kt` | The words in `res/values*` for code without a `Context`, and the locale that dates and numbers follow |
| `domain/Geo.kt` | Great circles, distances and the night side of the Earth |
| `domain/Turbulence.kt` | The turbulence estimate ([ADR 0004](adr/0004-estimate-turbulence-from-the-forecast-wind.md)) |
| `domain/Cabin.kt`, `domain/FlightNumber.kt` | Typical cabins by aircraft type; reading flight numbers as people write them |
| `data/Http.kt` | The HTTP client with its cache, JSON helpers and `friendly`, which turns a failure into a sentence |
| `data/Live.kt` | Live positions, trails, callsign routes and aircraft details |
| `data/Schedules.kt` | AeroDataBox (times, boards, punctuality) and Duffel (fares), with the user's keys |
| `data/Weather.kt` | Observed weather, turbulence warnings, wind along a route, FAA notices and rain |
| `data/Directory.kt` | The bundled airports, cities, airlines and routes, and the search over them |
| `data/Store.kt` | Saved flights, settings and key encryption |
| `ui/AppModel.kt` | The state of every screen: navigation stack, live traffic, searches and flight extras |
| `ui/Shell.kt` | The frame: map behind, sliding sheet and navigation bar, or a rail and a side panel on wide windows; decides what the map draws on each page |
| `ui/SheetMotion.kt` | Drag position and transitions between the expanded, middle and hidden positions |
| `ui/Glass.kt` | Shared downsampled map blur for the panel, controls and permanent dock, with opaque tints on older devices |
| `domain/Airframe.kt`, `data/Liveries.kt` | Which [bundled aircraft image](aircraft-images.md) fits a type and an airline |
| `ui/AircraftImages.kt` | Draws the side views, and gives the map the textures of the liveries in view |
| `ui/MapLayer.kt` | The MapLibre map: base style in Rasto's colours, layers, and movement between updates |
| `ui/Trips.kt`, `Flight.kt`, `Search.kt`, `Explore.kt` | The screens |
| `ui/Theme.kt`, `ui/Format.kt` | Colours, type, icons and shared components; how dates, durations and states read |

## Loading data

Every request goes through `AppModel.load`, which moves a `Load` value from `Busy` to `Ok` or `Fail`. `LoadView` draws those states in the same way on every screen, so a source that is down shows a sentence and never an empty panel.

Live traffic is polled only while the app is visible. Close up it asks adsb.lol, then adsb.fi if that fails; larger areas come from OpenSky, whose answer is reused for 90 seconds because anonymous access has a daily limit. When an update fails, the map says why and keeps the last answer, dimmed, for up to 150 seconds; the answer for a close view is dropped at once if the map now shows a large area. Between answers `MapLayer` updates projected positions while the app is visible. At wide zoom levels it builds features for the visible area and a buffer around it, always keeping the selected aircraft.

## Where data lives

| Store | Content |
| --- | --- |
| `rasto.json`, in the app's private files | Saved flights, notes, settings, the last map position, recent places and the encrypted keys |
| Android Keystore | The AES key that encrypts the service keys |
| HTTP cache | Recent answers of the data sources |
| `assets/` | Airports, cities, airlines, routes and aircraft images, updated with each release |

Nothing is copied by Android's backup: the encrypted keys could not be read on another phone.

## The bundled data

`tools/build_data.py` writes `airports.tsv`, `airlines.tsv` and `routes.bin` from open databases. `cities.tsv` is written by hand: it groups the airports of a city, corrects the city of airports registered under a smaller town, and gives each name in English and Portuguese. Search accepts names in both languages, whatever the language of the app.

`tools/build_liveries.py` draws the [aircraft images](aircraft-images.md) from FlightGear's models.

## Tests

JVM unit tests in `app/src/test`, with Robolectric where Android is needed:

- `DomainTest` covers the calculations; `DataTest` parses real and sample answers in `src/test/resources` and searches the bundled data.
- `ScreensTest` draws the main screens in English, and one in Portuguese, and saves them in `app/build/screens`.
- `TranslationsTest` checks that every language has every string with the same format arguments.
- `LiveServicesTest` calls the real services and only runs with `RASTO_LIVE=1`.

The map, live movement and notifications are checked by hand on a device or an emulator.
