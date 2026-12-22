# OpenBuien

OpenBuien is a free, open-source Android rain-alert app built entirely on **open data**. No ads, no
analytics, no trackers, no account and no backend server.

The interface is localized: **English is the default**, with Dutch translations (`values-nl`) used
automatically when the device language is Dutch. The primary target region is the Netherlands /
Belgium, where KNMI's 5-minute radar nowcast is available.

## Features

- **2-hour rain nowcast graph** with 5-minute steps for the Netherlands and surroundings, from the
  KNMI radar nowcast (`radar_forecast` 2.0). Outside the KNMI radar domain the app falls back to
  Open-Meteo's 15-minute precipitation.
- **Plain-language summary** above the graph, e.g. “Regen begint over ±25 min” or “Het blijft de
  komende 2 uur droog”.
- **Current weather** (temperature, feels-like, condition, wind, precipitation, cloud cover) and a
  **24-hour outlook** (hourly precipitation bars + scrollable hourly strip) from Open-Meteo.
- **Animated radar map**: KNMI radar nowcast frames over OpenStreetMap tiles (bundled Leaflet in a
  WebView), with play/pause, frame slider and a marker for the selected place.
- **Locations**: search places (Open-Meteo Geocoding / GeoNames), save multiple places, delete
  them, or use the current GPS location (reverse geocoded with OpenStreetMap Nominatim).
- **Rain alerts**: an opt-in notification on the selected location when rain starts, stops, or is
  expected within 90 minutes. Uses an inexact `AlarmManager` repeat (about every 15 minutes; Doze
  may delay it).
- **Optional KNMI WMS API key**: the free anonymous KNMI WMS has a small shared quota. A free
  **WMS API key** from the KNMI API Catalog (entered in the About screen) switches the app to the
  authenticated WMS endpoint with its own quota. KNMI issues a separate key per API (WMS, Open
  Data, EDR); an Open Data API key is rejected by the WMS. A “Test key” button checks the key
  against the WMS and reports 401/403 clearly.
- **Sources & privacy screen** with attribution and licences.

## Data sources and licences

| Use | Source | Licence |
| --- | --- | --- |
| 5-minute rain nowcast (NL/Benelux) | [KNMI Data Platform `radar_forecast` 2.0](https://dataplatform.knmi.nl/dataset/radar-forecast-2-0), WMS layer `precipitation_nowcast` | CC BY 4.0 |
| Current weather, 24h forecast, 15-min precipitation fallback | [Open-Meteo](https://open-meteo.com/) (combines open models such as DWD ICON, ECMWF, NOAA GFS) | Data CC BY 4.0; API free for non-commercial use |
| Place search | [Open-Meteo Geocoding](https://open-meteo.com/en/docs/geocoding-api) (GeoNames) | CC BY 4.0 |
| Reverse geocoding | [OpenStreetMap Nominatim](https://nominatim.org/) | ODbL |
| Map tiles | © OpenStreetMap contributors | ODbL |
| Map library | [Leaflet](https://leafletjs.com/) 1.9.4, bundled in `assets/radar` | BSD-2-Clause |

Rendered map data in the screenshots of this README is attributed inside the app; when reusing
this project, keep the KNMI, Open-Meteo, OpenStreetMap and Leaflet attributions visible.

> Open-Meteo's free API is intended for non-commercial use. Check their terms before publishing a
> commercial app. The direct OSM tile server is fine for light/demo use; for larger distribution use
> your own tile server or a commercial provider.

## How it works

- **Rain nowcast (KNMI)**: `GetCapabilities` supplies the current `reference_time`. A single
  `GetFeatureInfo` call with `TIME=reference/end` returns all 25 five-minute steps in mm/h for the
  pixel at the selected coordinates. Radar images are fetched with `GetMap` per time step.
- **Radar images**: the WebView loads Leaflet + OpenStreetMap tiles from local assets. Radar frames
  use dummy URLs; `WebViewClient.shouldInterceptRequest` downloads the real KNMI image in Kotlin, so
  the optional KNMI API key can be sent in the `Authorization` header and frames are cached per
  refresh. Frames are only preloaded two steps ahead, not all at once.
- **Open-Meteo**: one request per refresh fetches `current`, `hourly`, `daily` and `minutely_15`.
  Times are requested in GMT and converted to the device timezone for display.
- **No third-party runtime dependencies**: platform views, `HttpURLConnection`, `org.json`, and a
  bundled Leaflet for the map. Only test dependencies (JUnit, org.json) exist.

### Project layout

```
app/src/main/
  java/app/openbuien/
    MainActivity.kt            main screen, refresh flow, radar WebView, alerts switch
    LocationsActivity.kt       search, saved places, current GPS location
    AboutActivity.kt           sources, privacy, KNMI API key field
    data/
      KnmiRadarClient.kt       KNMI WMS URLs/parsing, radar frames, API-key header
      OpenMeteoClient.kt       Open-Meteo forecast/nowcast client + parsers
      PlaceSearchClient.kt     Open-Meteo geocoding + Nominatim reverse
      NowcastSummary.kt        rain start/stop/intensity summary logic
      LocationStore.kt         SharedPreferences storage (places, alerts, API key)
      Http.kt, Models.kt, Format.kt
    ui/RainGraphView.kt        custom filled line chart (Canvas)
    ui/HourlyPrecipChartView.kt custom 24-hour bar chart (Canvas)
    alerts/                    AlarmManager scheduler, rain check receiver, boot receiver
    util/DeviceLocation.kt     platform LocationManager helper (no Google Play Services)
  assets/radar/                index.html, radar.js, bundled Leaflet
  res/layout, res/drawable, res/values
app/src/test/java/app/openbuien/DataParsingTest.kt   JVM unit tests
```

## Build

Requirements: JDK 17 or newer and Android SDK with platform 36 (build-tools 36.0.0).

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21...'   # or any JDK 17+
./gradlew.bat :app:assembleDebug
./gradlew.bat :app:assembleRelease   # release build, signed with the debug key for local sideloading
./gradlew.bat :app:testDebugUnitTest
```

(The wrapper uses Gradle 8.13; AGP 8.10.1; Kotlin 2.1.20.)

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk` and the installable release
APK to `app/build/outputs/apk/release/app-release.apk`. The release build type is currently signed
with the local debug keystore so it can be sideloaded; replace that with your own release keystore
before publishing. Enable “Install unknown apps” on the phone or use
`adb install -r app/build/outputs/apk/release/app-release.apk`.

`sdk.dir` is read from `local.properties` (not committed).

## Verification

- Unit tests (`DataParsingTest`, 13 tests) cover Open-Meteo parsing, KNMI capability/nowcast
  parsing, URL construction (anonymous and API-key endpoints), place search/reverse parsing, the
  nowcast summary logic and English/Dutch formatting. All pass.
- The UI was exercised on a Pixel 4 XL (Android 17): main screen, radar animation, 24h chart,
  location search/saved list/delete, current location with permission flow, About screen, alert
  toggle, and a posted rain notification.
- During testing the phone had no internet (connected to an offline car hotspot), so the app was
  pointed at a temporary local relay (via `adb reverse`) that served the live Open-Meteo/OSM
  responses. KNMI's anonymous WMS quota was exhausted during the same test session, so the KNMI
  path on the phone was verified against a synthetic nowcast payload with the documented KNMI JSON
  shape plus a cached real KNMI radar image. The real KNMI WMS endpoints and all Open-Meteo /
  places endpoints were tested directly from the development PC before that. The test-only relay and
  URL overrides are not part of this repository.
- The optional WMS-key path follows KNMI's documented authenticated WMS endpoint and sends the key
  as-is in the `Authorization` header. Tested against the live KNMI endpoints: no header returns
  HTTP 401 “Authorization field missing”; an Open Data API key returns HTTP 403 “Access to this API
  has been disallowed” on the WMS, while that same key works on the Open Data API (`/open-data/v1/…`
  returns 200). The app's “Test key” button reports this as a rejected key and explains that a
  **WMS API key** from the API Catalog is required. Successful keyed WMS access could not be
  verified without a WMS API key.

## Known limitations / ideas

- KNMI radar coverage is the Netherlands and parts of Belgium/Germany; elsewhere the graph uses
  Open-Meteo's coarser 15-minute data and the radar card shows a message when KNMI is unavailable.
- The radar overlay is one fixed 1024×1024 image of the KNMI domain (not map tiles), so it is sharp
  at overview zoom and gets soft when zoomed in far.
- Rain alerts use inexact repeating alarms; Android Doze can delay them. They are not a replacement
  for official warnings (KNMI, NL-Alert).
- “My location” while the app is in the foreground is refreshed on resume; there is no background
  location tracking.
- No daily (multi-day) forecast card yet; the API already parses `daily` high/low for today.
- UI strings exist for English (default) and Dutch; other languages fall back to English, while
  place names from geocoding follow English/Dutch accordingly.

## Licence

Code: MIT (see `LICENSE`). Third-party components and their licences are listed in
`THIRD_PARTY_NOTICES.md` and in the table above.
OpenBuien is an independent project.
