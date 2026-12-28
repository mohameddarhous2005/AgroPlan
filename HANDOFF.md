# AgroPlan (مزرعتي) — handoff

## Architecture
Single module `app`, package `com.agroplan`.
- `app/src/main/java/com/agroplan/MainActivity.kt`: all UI, prefs, locale, calculator
- `.../Spray.kt`: top farm card, spray card, tier/DIY boxes, risk animations
- `.../Calc.kt`: pure dose math and Arabic digits
- `.../FollowUp.kt`: WorkManager follow-up notification
- `app/src/main/assets/plans.json`: crop plans
- `app/src/main/assets/diseases_db.json`: offline disease starter library
- `AiRouter.kt`: AI provider requests and fallback routing
- `AgroBrain.kt`: persistent learned cases and offline lookup
- `res/values` (Arabic, default), `res/values-en`; most newer labels use `tr(ar,en)` in Kotlin

## Build
Workflow `.github/workflows/build-apk.yml`: keep the repo's copy; never re-add `setup-android@v3`.
JDK 17, Gradle 8.7, AGP 8.5.2, Kotlin 2.0.20, compileSdk/targetSdk 34, minSdk 26.
Deps: compose-bom 2024.09.00 (material3, material-icons-core), activity-compose 1.9.2, work-runtime-ktx 2.9.1, compose animation. Permission: POST_NOTIFICATIONS.

## plans.json
Array of `{id, ar, en, icon, varieties:["ar|en"], plan:[entry], extras:[entry + variety]}`.
entry: `{month, ar, en, whyAr, whyEn, expectedAr, expectedEn, activeIngredient, priority(essential|recommended|optional), irrigation("after"|""), matureOnly}`. Empty activeIngredient = farm task.
Chemical entries also have `risk` (pest|rot|size|blossom, picks the animation), `tiers.best|mid|budget` and `diy` (list, empty).
Product: `{brandAr, brandEn, unit(ml|g), packSize, price, rate, basis(per100L|perFeddan), placeholder}`. `rate` stays null until copied from a real label. All brands, packs and prices are placeholders: set `placeholder:false` when replaced. DIY items use the same shape, only from an agronomist-approved recipe.
Ids: orange, mandarin, mango, banana. Data is NOT agronomist-reviewed.

## Prefs ("agro")
`lang, area_f, area_k, tank_l, water_l, low_{crop}, young_{crop}, var_{crop}, done_{year}_{uid}, tier_{uid}, diy_{uid}`, and phone overrides `{rate|pack|price|basis}_{uid}_{tier|diyN}` (they win over plans.json); uid = `{crop}_{month}_{en}`. Don't rename `en` titles (breaks records).
Unused since Phase 2 (not migrated): `plots_*, f_*, k_*, dose_*, pack_{uid}`.

## Features
- [x] Arabic RTL / English, 4 crop blocks, varieties, mature/young, low budget, dark/light
- [x] Online AI diagnosis/consultation learning; offline learned-case then disease-library fallback
- [x] Follow-up notification after 7 days; mango warning on mandarin
- [x] Phase 1: current-month timeline, full plan, card order Reason > Expected > Active
- [x] Phase 2: persistent top card (feddan, qirat, tank L, water L/feddan; one area shared by all crops), tier mini-cards with expandable calculation, Ready-made/DIY toggle, before/after animations, "Calculated for" line
- [ ] Phase 3: Notifications/WorkManager (twice-daily actionable reminders, Done/Skip with `skip_{year}_{uid}`, follow-up card, PHI countdown with `phiDays`), Permissions Gate, Dual Camera (scan/authenticity), Weather, Backup/restore
- [ ] Later: 4 bottom tabs, settings, tree count, combined WhatsApp list, budget cap, ledger, rescue plan, remote JSON update

## Rules
AI requests try online providers first; when unavailable, search learned cases and then the bundled disease library. Never invent mixes, doses, prices or PHI. Output only changed files; update this file after each phase.

GitHub Models was retired on July 30, 2026. Its former inference endpoint remains configured for useful HTTP diagnostics/fallback, but GitHub no longer serves model requests; use another configured provider for live AI.

## Resume here
1. Confirm the Actions build of Phase 2 passes (not compiled locally: only Calc.kt was compiled and tested, UI files syntax-checked).
2. Start Phase 3: daily worker + BroadcastReceiver for notification actions, then the permissions gate.
