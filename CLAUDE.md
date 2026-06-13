# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

WeatherMaster is a native Android weather app (Kotlin + Jetpack Compose), inspired by the Google Pixel weather app. GPL-3.0 licensed; translations are managed on Crowdin (`crowdin.yml`).

## Build & Run

Single Gradle module (`:app`). Java 17 toolchain, `compileSdk`/`targetSdk` 36, `minSdk` 24.

**Required setup:** the build reads `GEO_NAMES_USERNAME` from `local.properties` (project root) and **fails hard** without it — `GeoNames` is used for location search/timezone lookup. Add `GEO_NAMES_USERNAME=<username>` before building.

```bash
./gradlew assembleDebug          # build debug APK
./gradlew installDebug           # build + install on connected device/emulator
./gradlew lint                   # Android lint
./gradlew test                   # JVM unit tests (src/test)
./gradlew connectedAndroidTest   # instrumented tests (src/androidTest, needs device)
./gradlew testDebugUnitTest --tests "com.pranshulgg.weathermaster.ExampleUnitTest"  # single test
```

Note: the existing `test`/`androidTest` files are boilerplate (`ExampleUnitTest`, `ExampleInstrumentedTest`) — there is no real test suite yet.

Dependencies are managed via the version catalog at `gradle/libs.versions.toml`. Key libs: Hilt (DI), Room (persistence, KSP), Retrofit + Gson + OkHttp (networking), Coil (images), `commons-suncalc` (astronomy), MaterialKolor (dynamic theming), `reorderable` (drag-and-drop lists).

## Architecture

All code lives under `app/src/main/java/com/pranshulgg/weathermaster/`, split into three top-level layers:

- **`core/`** — cross-cutting infrastructure: `di/` (single `AppModule` Hilt module), `model/` (domain models, JSON DTOs, and the `sources` enums), `network/` (Retrofit APIs + source repositories), `prefs/`, `ui/` (shared components, navigation, theme, snackbar), `utils/`.
- **`data/`** — `local/` (Room: `dao/`, `entity/`, `mapper/`), `repository/` (repository interfaces + DB-backed repos), `provider/` (source/location providers).
- **`feature/`** — one package per screen (`main`, `daily`, `locations`, `search`, `settings`, `intro`), each with its own `ui/`, `components/`, and a `ViewModel`. `feature/shared/` holds the app-wide `WeatherViewModel`.

Entry points: `WeatherMasterApplication` (`@HiltAndroidApp`), `MainActivity` (`@AndroidEntryPoint`, sets `WeatherMasterApp()` Compose content), navigation in `core/ui/navigation/AppNavHost.kt`.

### Multi-source weather (the central abstraction)

The app fetches weather from pluggable **sources**. `WeatherSource` (`core/model/sources/WeatherSource.kt`) enumerates them: `OPEN_METEO` (global default) and `NWS` (US only). `getWeatherSourcesForCountry()` / `getWeatherSourcesGlobal()` decide which sources are offered per location.

`WeatherRepositoryProvider.getRepository(source)` maps a `WeatherSource` to its concrete `WeatherRepository` implementation (`OpenMeteoRepository`, `NwsRepository`). Each source repository:
1. Lives under `core/network/sources/weather/<source>/` with its own Retrofit `Api` (companion `create()` factory configuring OkHttp + Gson) and JSON DTOs.
2. Implements the `WeatherRepository` interface — `getWeather(location, isManualRefresh, isForceRefresh): WeatherResult`.
3. Checks the Room cache first (`shouldReturnWeatherCache` / `isWeatherCacheSafe` in `core/utils/weather/cache/`), fetches on miss, persists via mappers, and returns `WeatherResult.{Success, Error(cacheWeather), RefreshNotAvailable}`. On network error it falls back to cached data when cache-safe; refreshes are rate-limited (returns `RefreshNotAvailable`).

**Adding a weather source** means: add the enum value, the country mapping, a network API + DTOs, a `WeatherRepository` impl + mappers, wire it into `AppModule` and `WeatherRepositoryProvider`. The `WeatherDataReconcilerRepository` cleans up stale per-source data when a location switches source.

### Model & data flow layering

Three model representations, connected by mappers in `data/local/mapper/`:
- **JSON DTOs** (`core/network/.../json/`) — raw API shapes, deserialized by Gson.
- **Room entities** (`data/local/entity/`) — persisted shapes (e.g. `CurrentWeatherEntity`, `HourlyWeatherEntity`, `DailyWeatherEntity`, keyed by `location.id`).
- **Domain models** (`core/model/domain/`) — what the UI consumes (`Weather`, `Location`, etc.).

`WeatherViewModel` (shared) drives the main flow: it observes locations and units as Flows, holds `MainScreenWeatherUiState`, and on `getWeather()` runs weather + air-quality fetches concurrently (air quality fails silently). Errors surface through `SnackbarManager` via `AppException.toMessageRes()`.

### Persistence & preferences (two separate systems)

- **Room** (`WeatherMasterDatabase`, version 37) stores locations, weather, air quality, units, customizable home-screen "blocks", and NWS grid points. It uses `fallbackToDestructiveMigration(true)` — **there are no hand-written migrations; bumping the schema wipes the DB.** Schemas are exported to `app/schemas/`.
- **`AppPrefs`** (`core/prefs/AppPrefs.kt`) is a singleton backed by SharedPreferences (`PreferencesHelper`) for lightweight UI prefs (theme, search source). It is exposed to Compose via `AppPrefsState` / `LocalAppPrefs` and **initialized in `MainActivity.onCreate` before `super`** — not part of Room.

### UI

Jetpack Compose + Material3 (alpha) throughout. Theming supports light/dark, custom seed color, and dynamic color (MaterialKolor), with `ThemeVariantType` variants — see `core/ui/theme/`. The home screen is composed of reorderable "weather blocks" (`WeatherBlock` domain model + `WeatherBlocksRepository`).
