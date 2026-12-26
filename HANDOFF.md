# AgroPlan (مزرعتي) — handoff

## Architecture
Single module `app`, package `com.agroplan`.
- `app/src/main/java/com/agroplan/MainActivity.kt`: all UI, prefs, locale, calculator
- `.../FollowUp.kt`: WorkManager follow-up notification
- `app/src/main/assets/plans.json`: crop plans
- `res/values` (Arabic, default), `res/values-en`; most newer labels use `tr(ar,en)` in Kotlin

## Build
Workflow `.github/workflows/build-apk.yml`: keep the repo's copy; never re-add `setup-android@v3`.
JDK 17, Gradle 8.9, AGP 8.5.2, Kotlin 2.0.20, compileSdk/targetSdk 34, minSdk 26.
Deps: compose-bom 2024.09.00 (material3, material-icons-core), activity-compose 1.9.2, work-runtime-ktx 2.9.1. Permission: POST_NOTIFICATIONS.

## plans.json
Array of `{id, ar, en, icon, varieties:["ar|en"], plan:[entry], extras:[entry + variety]}`.
entry: `{month, ar, en, whyAr, whyEn, expectedAr, expectedEn, activeIngredient, priority(essential|recommended|optional), irrigation("after"|""), matureOnly}`. Empty activeIngredient = farm task.
Ids: orange, mandarin, mango, banana. Data is NOT agronomist-reviewed.

## Prefs ("agro")
`lang, low_{crop}, young_{crop}, var_{crop}, plots_{crop}, f_{crop}_{i}, k_{crop}_{i}, dose_{uid}, pack_{uid}, done_{year}_{uid}`; uid = `{crop}_{month}_{en}`. Don't rename `en` titles (breaks records).

## Features
- [x] Arabic RTL / English, gear switches language
- [x] 4 crop blocks, variety checkboxes, mature/young, system dark/light
- [x] Low budget = essential only
- [x] Multi-plot feddan/kirat calculator (dose from label), per-item share
- [x] Follow-up notification after 7 days; mango warning on mandarin
- [x] Phase 1: current-month timeline, full plan, card order Reason > Expected > Active
- [ ] Phase 2: Done/Skip, twice-daily actionable reminders, status indicator, follow-up card (3 buttons), PHI countdown, `phiDays`
- [ ] Phase 3: 4 bottom tabs, permissions gate, settings (theme, times, fertilizer log)
- [ ] Phase 4: tree count, tank calculator, combined WhatsApp list, budget cap + catch-up, ledger
- [ ] Phase 5: product tiers/combos, Ready-Made vs DIY (only approved data with registered names and prices), before/after animations
- [ ] Phase 6: scan/authenticity cameras, rescue plan, weather
- [ ] Phase 7: remote JSON update, backup/restore

## Rules
Offline-first; network only for Update and Weather. Never invent mixes, doses, prices or PHI. Output only changed files; update this file after each phase.

## Resume here
1. Confirm the Actions build of Phase 1 passes.
2. Start Phase 2: add `skip_{year}_{uid}` pref, show Skipped in full plan, daily worker with notification actions via a BroadcastReceiver.

## Push
    git add HANDOFF.md app/src/main/java/com/agroplan/MainActivity.kt app/src/main/assets/plans.json
    git commit -m "Phase 1: timeline, full plan, spray card order"
    git push origin main
