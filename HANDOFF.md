# AgroPlan (مزرعتي) — handoff

## Architecture
Single module `app`, package `com.agroplan`.
- `app/src/main/java/com/agroplan/MainActivity.kt`: five-tab UI, prefs, locale, calculator, weather forecast, crop plans
- `.../PlotNotebook.kt` and `.../PlotStore.kt`: versioned plot notebook, legacy preference migration, and plot-scoped farm preferences
- `.../PlotComponents.kt`: bilingual empty state and plot create/switch/rename/delete UI
- `.../UiSettings.kt`: persisted performance, power-saver, and theme settings with a live Compose visual profile
- `.../AgroVisuals.kt`: shared locally drawn animated farm glyphs, wordmark, adaptive six-mode palettes/shapes, and seasonal scenes
- `.../FarmLocation.kt` / `.../FarmLocationPickerDialog.kt`: validated plot-scoped coordinates, OpenStreetMap/Leaflet picker, Nominatim search, and tap-triggered GPS
- `.../AppLanguage.kt` / `.../AppTour.kt`: per-app Arabic/English locale selection and persistent tour navigation state
- `.../Spray.kt`: top farm card, spray card, tier/DIY boxes, risk animations
- `.../Calc.kt`: pure dose math and Arabic digits
- `.../FollowUp.kt`: WorkManager follow-up, power-aware plan review/weather polling, and official-feed refresh
- `.../OfficialKnowledge.kt`: registered HTTPS sources, per-plot update review/rollback, learning, and planting-wizard persistence
- `.../FarmNotifications.kt`: plot-scoped notification center and read state
- `.../StructuredAiCards.kt`: bounded AI recommendation and non-chemical spray-advice cards
- `.../PlantingWizardUi.kt` / `.../Phase5Dialogs.kt`: persistent planting workflow and source/learning/notification dialogs
- `app/src/main/assets/plans.json`: crop plans
- `app/src/main/assets/diseases_db.json`: offline disease starter library
- `AiRouter.kt`: AI provider requests and fallback routing
- `AgroBrain.kt`: persistent learned cases and offline lookup
- `app/src/main/res/xml/file_paths.xml`: FileProvider access limited to camera cache
- `res/values` (Arabic, default), `res/values-en`; most newer labels use `tr(ar,en)` in Kotlin

## Build
Workflow `.github/workflows/build-apk.yml`: keep the repo's copy; never re-add `setup-android@v3`.
JDK 17, Gradle 8.7, AGP 8.5.2, Kotlin 2.0.20, compileSdk/targetSdk 34, minSdk 26.
Deps: compose-bom 2024.09.00 (material3, material-icons-core), activity-compose 1.9.2, work-runtime-ktx 2.9.1, compose animation, AndroidX Core, ExifInterface, CameraX 1.4.2, lifecycle-runtime-compose 2.8.6, JUnit 4.13.2 for local unit tests. Permissions: CAMERA, POST_NOTIFICATIONS, and coarse/fine location requested only when the user taps GPS.

## plans.json
Array of `{id, ar, en, icon, varieties:["ar|en"], plan:[entry], extras:[entry + variety]}`.
entry: `{month, ar, en, whyAr, whyEn, expectedAr, expectedEn, activeIngredient, priority(essential|recommended|optional), irrigation("after"|""), matureOnly}`. Empty activeIngredient = farm task.
Chemical entries also have `risk` (pest|rot|size|blossom, picks the animation), `tiers.best|mid|budget` and `diy` (list, empty).
Product: `{brandAr, brandEn, unit(ml|g), packSize, price, rate, basis(per100L|perFeddan), placeholder}`. Rates and prices stay null until copied from a real label. Unreviewed historic entries retain their crop/pest and named ingredient as explicitly unverified, but discard sample products, rates, prices, pack sizes, and DIY mixes; farmers enter their own label data in the plot-scoped calculator. DIY items require an agronomist-approved recipe.
Ids: orange, mandarin, mango, banana. Data is NOT agronomist-reviewed.

## Prefs ("agro")
`lang`, AI settings/keys, notification preferences, sync configuration, `ui_performance_mode`, `ui_power_saver`, and `ui_theme_mode` remain app-wide. Farm records such as `custom_crops_v1`, `ledger_v1`, `scan_logs_v1`, crop plans, irrigation/farm inputs, task completion, PHI, spray/DIY selections and overrides, weather settings, and review state are stored under `plot_data_<plotId>_<key>` by `PlotStore`; callers continue using `Context.prefs()`. Existing unscoped farm records migrate to `legacy_farm` without deleting their values. New installs start with no plots or demo crops. Don't rename `en` titles (they are part of existing task keys).

## Features
- [x] Arabic RTL / English, 4 crop blocks, varieties, mature/young, low budget, dark/light
- [x] Online AI diagnosis/consultation learning; offline learned-case then disease-library fallback
- [x] AI key auto-detection and health checks for Gemini, OpenRouter, OpenAI, Anthropic, Groq, Hugging Face, and custom OpenAI-compatible endpoints, with provider/model fallback
- [x] CameraX fullscreen capture with best available JPEG resolution, guarded HDR/Night extensions, focus/zoom, Arabic hints, saveable private-image paths, and bundled Readex Pro typography (SIL OFL license in assets)
- [x] Two-stage camera analysis, EXIF-aware original-image crops and non-mirrored LTR overlays; uncertain diagnoses cannot supply treatments or dosages
- [x] Follow-up notification after 7 days; mango warning on mandarin
- [x] Phase 1: current-month timeline, full plan, card order Reason > Expected > Active
- [x] Phase 2: persistent top card (feddan, qirat, tank L, water L/feddan; one area shared by all crops), tier mini-cards with expandable calculation, Ready-made/DIY toggle, before/after animations, "Calculated for" line
- [x] Five Arabic bottom tabs for home, crops/plans, weather/spray, smart camera, and farm log
- [x] Phase 2: clean zero-plot first run; bilingual plot notebook with isolated plot records and legacy farm-data migration
- [x] Phase 3: live Ultra/Balanced/Lite and Power Saver controls; system/dark-glow/high-contrast-light themes
- [x] Open-Meteo five-day forecast and hourly rain/wind/heat spray guidance for each plot's saved global coordinates and forecast-local timezone
- [x] Seasonal crop plans saved to home; power-aware 14/30-day plan reviews and 6/12-hour weather checks; toggleable notifications
- [x] Farm log and existing crop/tree plans retained
- [x] Phase 4: crop-specific plan entries restored from the bundled plan history; unreviewed active ingredients are labeled as such, while placeholder products/doses/prices are stripped and calculations require product-label inputs
- [x] Phase 4: Egypt Crops seasonal selector is limited to winter and summer; Banana remains available from the Trees flow
- [x] Phase 4: CI runs `:app:testDebugUnitTest` before building the signed debug APK
- [ ] Treatment proposal comparison card with explicit user approval before replacing an existing treatment
- [ ] Verified crop-specific planting spacing/depth guidance; current plans direct users to seed labels/local extension advice
- [ ] Broader backup/restore and remaining follow-up actions
- [x] Phase 5: source-attributed official update queue with explicit review, re-check-before-apply, guarded rollback, and notifications routed to the originating plot; AI scouting ideas are explicitly unverified and never saved as alerts
- [x] Phase 5: per-plot learning from field/spray outcomes; unverified treatment details are excluded from AI context and legacy AI treatment proposals cannot be approved
- [x] Phase 5: structured market and spray cards; AI output fields containing medicine, pesticide, dosage, or PHI language are withheld
- [x] Phase 5: persisted six-step planting wizard with editable custom varieties and area allocations; spacing and seedling counts are not invented
- [x] Phase 6: per-plot validated global location with interactive OSM map pin, Nominatim place search, optional GPS, legacy Egypt-coordinate fallback, and worldwide forecast/worker context
- [x] Phase 6: adaptive launcher icon, localized app label/per-app Arabic-English locale, Readex Pro wordmark, reusable custom glyphs, and LTR weather metrics
- [x] Phase 6: six persistently switchable visual experiences, hemisphere-aware seasonal scenes/manual previews, immediate motion transitions, and Power Saver motion/background override
- [x] Phase 6: first-run tour is shown without plots or demo data; spotlight targets real sections and persists Back/Next/Skip-section/Finish state

## Rules
AI requests try online providers first; when unavailable, search learned cases and then the bundled disease library. Never invent mixes, doses, prices or PHI. Output only changed files; update this file after each phase.

AI routing uses Gemini (`gemini-2.5-flash` / `gemini-2.5-flash-lite`) and OpenRouter `:free` models with automatic provider fallback. Do not add GitHub Models. New plots retain the existing 10th of Ramadan / Sharqia coordinates until a user searches, taps the map, or opts into GPS.

## Phase 4 audit and safety decisions
- Phase 1 signing configuration and CI keystore setup were present. The API-key sanitizer was extended for all newly supported providers and remains applied to local backup/Drive export paths. Camera images are copied into private storage; Smart Camera capture paths and image-path lists now survive recreation/process restoration.
- Phase 2 zero-plot startup and plot-scoped storage remain in `PlotStore`; new calculator values continue through plot-aware preferences. Phase 3 persisted visual settings and power-aware schedules were left intact and remain the app-wide source for the live theme/performance profile.
- The workflow previously built the APK without running unit tests; it now runs `gradle :app:testDebugUnitTest` first.
- Crop history (`447dd81` and earlier plan revisions) contains crop-specific tasks, active-ingredient names, and placeholder product tiers. `CropPlanLibrary` now uses those crop plans instead of generic annual templates. Because those pesticide records are not agronomist-reviewed, the UI identifies their ingredients as unverified, removes sample product/price/rate/pack data and DIY recipes, and calculates tank preparations, packs, and cost only from values entered from the product label. PHI remains user-supplied; no default is inferred.
- Smart Camera previously lacked in-app CameraX capture, quality-aware extension selection, and complete durable image-path restoration. These are now provided with resolution fallback, user-visible capture hints/errors, EXIF-aware original-file crops, and LTR image coordinates. AI-suggested medicines/dosages remain gated from camera results.
- Added focused unit tests for provider detection/health, coordinate rotation and non-mirroring, camera no-hazard/uncertainty safety, key sanitization, and unreviewed crop-plan data filtering.

## Phase 5 audit and safety decisions
- Phase 1–4 signing, private image storage, API-key sanitization, plot migration, and visual settings were retained. New learning, update, notification, and planting-wizard keys use the existing `PlotStore` plot-scoped preference mechanism; app-wide visual settings remain untouched.
- The old scheduled AI plan-review and launch-time AI outbreak paths could create unverified alerts or treatment changes. Scheduled review now checks opt-in HTTPS JSON feeds from the built-in source allowlist (MOA, ARC, APC, EPPO, FAO); a feed URL is intentionally blank until configured. The on-demand AI feature remains as explicitly unverified scouting ideas only. Failed sources retain their check error and do not produce updates. ARC and APC endpoints could not be transport-verified during development, so they are not represented as content-verified sources.
- Feed documents use an `updates` array. Each row must include an active plot crop `cropId`, `kind` (`treatment`, `withdrawal`, `outbreak`, or `guidance`), and at least one `sources` item with a registered `sourceId`/exact source name, official-host HTTPS `url`, `publicationDate`, and non-empty `summary`. Treatment rows additionally require `entryKey` (matching the plan entry's Arabic or English task), `currentValue`, and `proposedValue`. A reachable source URL is not proof that every recommendation is correct; the UI says so and requires farmer review. Treatment changes re-check the source and preserve before/after snapshots; rollback is refused if the plan changed after application.
- Added per-plot learning and notification state. Spray-outcome treatment names enter future AI context only if the plan has official source reports; other learning is contextual observation, not a prescription. Legacy AI-generated treatment proposals are retained but no longer approved.
- Existing unscoped AgroBrain lessons/advice migrate to the sole plot (or `legacy_farm`) when that association is unambiguous. Manual reports are bound to their plot and remain separate from official-source alerts; legacy AI alerts are not promoted.
- Imported "official" alerts are demoted to manual/unverified reports; locally saved official alerts additionally require a registered source identity, official HTTPS host, and a verification timestamp.
- Added a six-step per-plot planting wizard for area, soil, drainage, salinity, water source, date, varieties, and manual area allocations. Its arithmetic allocation is not a planting-density recommendation; verified spacing/depth remains unavailable until an eligible reviewed source is supplied.
- Added focused tests for trusted HTTPS host checks, active-plot feed filtering, treatment provenance, recommendation/spray-card filtering, custom area allocations, plot-scoped Phase 5 preference keys, alert source/import gating, and safe legacy learning migration. The checkout has no Gradle wrapper or installed Gradle command; use the GitHub workflow's Gradle 8.7 test/build steps to validate.

## Phase 6 QA checklist
- Confirm fresh install has no plots or crop demo data; dismiss the tour, add a plot, and verify its name and location are saved independently from a second plot.
- Select a worldwide map location, search a place, and test GPS only after tapping its action; deny the permission and confirm map/search remain available. Check old saved `region_id` values still fall back to the matching Egyptian coordinates.
- Confirm the home forecast and scheduled weather worker use saved coordinates, and spray windows use the forecast's local timezone.
- Cycle all six visual modes, seasons/hemisphere previews, Ultra/Balanced/Lite, Power Saver, and all three themes without recreating the activity; confirm Power Saver stops motion and still retains settings/data.
- Test Arabic/English app names and per-app language settings on Android 13+, then verify RTL text and left-to-right weather values.
- Start the tour with zero plots, navigate Back/Next/Skip section through each spotlight, finish, relaunch, and verify completion persists; replay it from Settings.
- Verify adaptive launcher icon on Android 8+, high-contrast light and dark/glow readability, and map/forecast fallback when offline.
- Unit tests cover location validation/storage/fallback, hemisphere seasons and manual preview, locale tags, tour state, and existing UI preference persistence. This checkout does not include `gradlew` and no system Gradle executable is available; CI is the build/test authority.

## Phase 7 implementation and QA
- Expanded the plot-scoped planting wizard to seven stages with crop-aware salinity gates, explicit suitability review, multi-variety area allocation, and screened custom-variety notes. Existing saved month names and ISO year-month/date strings are converted to the new month selection without discarding their original text.
- Added source-labeled planting windows and variety catalogs, salinity/suitability guidance, and a clear unavailable response instead of a fabricated regional soil/water salinity estimate. Planting windows and cultivar notes retain their source/uncertainty caveats.
- Added collapsible, bilingual monthly care categories for irrigation, nutrition, field operations, and recorded plan tasks to the current-month and annual-plan views. Guidance avoids fixed irrigation intervals, unverified nutrient/pesticide rates, and routine spray suggestions; active crop tasks remain visible.
- Added bilingual field glossary dialogs with grouped terms in care panels and direct help for planting month, variety, salinity, and PHI concepts. Added category metadata to bundled plans and plans generated by `CropPlanLibrary`.
- Added focused unit tests for planting-month compatibility, sensitive-crop lab gates, missing regional data, unsafe custom notes, monthly care categories, salinity cautions, and glossary localization/fallback.
- Verification limitation: this checkout has no Gradle wrapper, installed Gradle command, or Java runtime. Run `:app:testDebugUnitTest` and `:app:assembleDebug` in GitHub Actions before treating the phase as release-verified.

## Phase 7 QA checklist
- Load an existing saved wizard containing an English month name, Arabic month name, or ISO date and confirm the new month selector is populated; save and reopen the wizard.
- Test banana/mango salinity step with and without lab values or explicit acknowledgement; verify high salinity remains blocked at the suitability step unless the user explicitly overrides it.
- Expand all four care categories in the current month and several annual months; confirm task text and seasonal guidance are bilingual, plot-specific, and do not prescribe pesticide/nutrient rates.
- Open grouped glossary dialogs in Arabic and English from care, planting, and PHI screens; verify they remain scrollable on smaller screens.
- Confirm no regional salinity number appears without a verified plot-specific dataset; validate category metadata on both bundled and generated crop plans.
- Run `gradle :app:testDebugUnitTest` and `gradle :app:assembleDebug` in CI, then inspect the workflow result before release.

## Resume here
1. Use the latest GitHub Actions run to confirm `:app:testDebugUnitTest` and `:app:assembleDebug`; local Gradle is unavailable in this checkout.
2. Add verified crop-specific spacing/treatment data only after suitable agronomic sources are available.
