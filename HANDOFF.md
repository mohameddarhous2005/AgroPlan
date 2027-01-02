# AgroPlan (مزرعتي) — handoff

## Architecture
Single module `app`, package `com.agroplan`.
- `app/src/main/java/com/agroplan/MainActivity.kt`: five-tab UI, prefs, locale, calculator, weather forecast, crop plans
- `.../PlotNotebook.kt` and `.../PlotStore.kt`: versioned plot notebook, legacy preference migration, and plot-scoped farm preferences
- `.../PlotComponents.kt`: bilingual empty state and plot create/switch/rename/delete UI
- `.../UiSettings.kt`: persisted performance, power-saver, and theme settings with a live Compose visual profile
- `.../Spray.kt`: top farm card, spray card, tier/DIY boxes, risk animations
- `.../Calc.kt`: pure dose math and Arabic digits
- `.../FollowUp.kt`: WorkManager follow-up, 14-day plan review, and weather alerts
- `app/src/main/assets/plans.json`: crop plans
- `app/src/main/assets/diseases_db.json`: offline disease starter library
- `AiRouter.kt`: AI provider requests and fallback routing
- `AgroBrain.kt`: persistent learned cases and offline lookup
- `app/src/main/res/xml/file_paths.xml`: FileProvider access limited to camera cache
- `res/values` (Arabic, default), `res/values-en`; most newer labels use `tr(ar,en)` in Kotlin

## Build
Workflow `.github/workflows/build-apk.yml`: keep the repo's copy; never re-add `setup-android@v3`.
JDK 17, Gradle 8.7, AGP 8.5.2, Kotlin 2.0.20, compileSdk/targetSdk 34, minSdk 26.
Deps: compose-bom 2024.09.00 (material3, material-icons-core), activity-compose 1.9.2, work-runtime-ktx 2.9.1, compose animation, AndroidX Core, ExifInterface, JUnit 4.13.2 for local unit tests. Permissions: CAMERA, POST_NOTIFICATIONS.

## plans.json
Array of `{id, ar, en, icon, varieties:["ar|en"], plan:[entry], extras:[entry + variety]}`.
entry: `{month, ar, en, whyAr, whyEn, expectedAr, expectedEn, activeIngredient, priority(essential|recommended|optional), irrigation("after"|""), matureOnly}`. Empty activeIngredient = farm task.
Chemical entries also have `risk` (pest|rot|size|blossom, picks the animation), `tiers.best|mid|budget` and `diy` (list, empty).
Product: `{brandAr, brandEn, unit(ml|g), packSize, price, rate, basis(per100L|perFeddan), placeholder}`. `rate` stays null until copied from a real label. All brands, packs and prices are placeholders: set `placeholder:false` when replaced. DIY items use the same shape, only from an agronomist-approved recipe.
Ids: orange, mandarin, mango, banana. Data is NOT agronomist-reviewed.

## Prefs ("agro")
`lang`, AI settings/keys, notification preferences, sync configuration, `ui_performance_mode`, `ui_power_saver`, and `ui_theme_mode` remain app-wide. Farm records such as `custom_crops_v1`, `ledger_v1`, `scan_logs_v1`, crop plans, irrigation/farm inputs, task completion, PHI, spray/DIY selections and overrides, weather settings, and review state are stored under `plot_data_<plotId>_<key>` by `PlotStore`; callers continue using `Context.prefs()`. Existing unscoped farm records migrate to `legacy_farm` without deleting their values. New installs start with no plots or demo crops. Don't rename `en` titles (they are part of existing task keys).

## Features
- [x] Arabic RTL / English, 4 crop blocks, varieties, mature/young, low budget, dark/light
- [x] Online AI diagnosis/consultation learning; offline learned-case then disease-library fallback
- [x] Gemini/OpenRouter automatic fallback; only the configured Gemini models and OpenRouter `:free` models
- [x] URI-based camera/gallery image flow, camera permission, EXIF-aware downscaling, and JPEG vision payloads
- [x] Follow-up notification after 7 days; mango warning on mandarin
- [x] Phase 1: current-month timeline, full plan, card order Reason > Expected > Active
- [x] Phase 2: persistent top card (feddan, qirat, tank L, water L/feddan; one area shared by all crops), tier mini-cards with expandable calculation, Ready-made/DIY toggle, before/after animations, "Calculated for" line
- [x] Five Arabic bottom tabs for home, crops/plans, weather/spray, smart camera, and farm log
- [x] Phase 2: clean zero-plot first run; bilingual plot notebook with isolated plot records and legacy farm-data migration
- [x] Phase 3: live Ultra/Balanced/Lite and Power Saver controls; system/dark-glow/high-contrast-light themes
- [x] Open-Meteo five-day forecast and hourly rain/wind/heat spray guidance for the configured Egyptian region
- [x] Seasonal crop plans saved to home; power-aware 14/30-day plan reviews and 6/12-hour weather checks; toggleable notifications
- [x] Farm log and existing crop/tree plans retained
- [ ] Treatment proposal comparison card with explicit user approval before replacing an existing treatment
- [ ] Verified crop-specific planting spacing/depth guidance; current plans direct users to seed labels/local extension advice
- [ ] Broader backup/restore and remaining follow-up actions

## Rules
AI requests try online providers first; when unavailable, search learned cases and then the bundled disease library. Never invent mixes, doses, prices or PHI. Output only changed files; update this file after each phase.

AI routing uses Gemini (`gemini-2.5-flash` / `gemini-2.5-flash-lite`) and OpenRouter `:free` models with automatic provider fallback. Do not add GitHub Models. The default weather region is 10th of Ramadan / Sharqia; no GPS location is used.

## Resume here
1. Run `gradle :app:compileDebugKotlin :app:testDebugUnitTest` with Gradle, JDK 17, and Android SDK installed; this checkout has no Gradle wrapper.
2. Add the treatment comparison/approval flow and verified crop-specific spacing data only after suitable agronomic sources are available.
