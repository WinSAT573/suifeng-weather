# Suifeng Weather · 随风天气

[简体中文](README.md) | [English](README.en.md)

A native Android weather app: Kotlin + Jetpack Compose, Liquid Glass visuals
(built on [Glasmio](https://github.com/neoruaa/Glasmio)), spring motion
parameters borrowed from mochi-compose. China-first data, zero paid APIs,
zero API keys.


<p align="center">
  <img src="docs/screenshots/home-beijing-clear.jpg" width="220" alt="Beijing · Clear" />
  <img src="docs/screenshots/home-shanghai-rain.jpg" width="220" alt="Shanghai · Light rain" />
  <img src="docs/screenshots/city-management.jpg" width="220" alt="City management" />
  <img src="docs/screenshots/home-guangzhou-rain.jpg" width="220" alt="Guangzhou · Rain and cold warning" />
</p>

## Features

- **Home**: city + large temperature, one-line going-out advice,
  precipitation countdown, hourly forecast, 7-day outlook expandable to
  15 days (temperature bars on one shared axis), metric tile grid
- **Warning translator**: official warning bulletins condensed into up to
  3 action items (e.g. "stay out of the mountains tonight"), with the
  official text one tap away; duplicates merged, multiple warnings folded
- **Laundry window**: best drying hours and bring-in time computed from
  humidity / wind / cloud / precipitation; hidden when no good window
- **Life indices**: clothing advice down to specific garments, UV
  (estimated and labeled), car wash, best exercise window
- **Family care**: remark names on saved cities (e.g. "Mom's place") with
  an optional merged morning reminder
- **Real-time weather visual engine**: a full scene system driven by real
  weather data -- clear (sun glow, dust motes, time-of-day colour),
  few-clouds / cloudy / overcast (layered volumetric cloud flow), rain /
  storm (multi-depth drops, gusts, splashes, curtains, glass droplets),
  thunder (random lightning), snow (rotating flakes), fog / haze / dust,
  rainbow; scenes morph via parameter interpolation, object pooling +
  adaptive quality, per-scene preview in settings
- **Metric details**: feels-like, humidity, wind (compass follows phone
  heading), pressure, precipitation, visibility, sunrise/sunset, cloud
  cover and air quality, each a full page with truthful charts
  (monotone interpolation, real time axis)
- **City management**: district-level search in China (single result),
  preview before adding, long-press drag reorder, swipe to remark/delete;
  located city pinned first; swipe home to switch cities
- **Customization**: long-press home cards and tiles to reorder, delete
  (animated), add back, or restore defaults
- **Home-screen widget** (Glance), warning notifications (WorkManager),
  tablet layout, °C/°F toggle
- **Multi-source cross-check**: in China hybrid mode three sources vote on
  precipitation phase (rain / sleet / snow); a rain-to-snow change is called
  out on the home screen ("raining now, turning to snow this afternoon")
- **Weather x time-of-day palette**: clear, rain, snow, overcast and fog each
  own a hue family, dawn/dusk warm the horizon, temperature bars use an
  absolute colour scale, transitions crossfade
- Cache-first instant open with silent refresh; location is only used
  on-device to match a city — no account, no personal data uploaded

## Data sources & credits

No paid APIs and no embedded keys:

| Purpose | Source |
| --- | --- |
| China observations / hourly / warnings / metrics | [China Meteorological Administration](https://weather.cma.cn) public endpoints |
| China days 8–15, AQI / PM2.5 | China Weather Network (via the sojson mirror API) |
| Global cities; precipitation-phase cross-check in China | [Open-Meteo](https://open-meteo.com) |

Data source is selectable in Settings: China hybrid (default) / CMA only /
China Weather Network only; global cities always use Open-Meteo. Stale or
missing station forecasts silently fall back, and the UI does not emphasize
sources. The precipitation countdown is estimated from 3-hourly forecasts —
no fake minute-level precision; dew point and sunrise/sunset are computed
locally.

**Disclaimer**: weather data belongs to its respective providers. This
project is for learning purposes only and makes no guarantee of accuracy,
completeness, or timeliness. Warning action items are general guidance and
do not replace official warnings; rely on official releases for important
decisions. Use at your own risk.

## Build

Requires JDK 21 and the Android SDK (compileSdk 37.1, minSdk 31,
targetSdk 37).

```sh
./gradlew :app:assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Without signing config the build falls back to the debug signature, so a
fresh clone builds and installs directly. For release signing, bring your
own keystore under `signing/` (git-ignored — never commit it). Dependencies
come from google() / mavenCentral(); `.local-maven` is only an offline
build cache and is not part of the source package.

Data-layer self-check: `python3 verify_data.py`

## Design principles

- Subtraction over feature-stacking; full-page push navigation, no
  bottom-sheet pop-up menus
- Cards share the same true Liquid Glass material as the top buttons;
  backgrounds are weather × day/night gradients — no photographic
  textures, no cartoon weather
- Truthful charts: monotone interpolation, real time axis, labeled units,
  no invented peaks

## License

[MIT](LICENSE) © 2026 winset (WinSAT573)
