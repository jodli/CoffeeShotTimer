# Coffee Shot Timer

Android espresso tracking app using Clean Architecture, MVVM, Jetpack Compose, Room, and Hilt (KSP).
For product context, voice, and UX principles see [PRODUCT.md](PRODUCT.md). For visual design tokens see [DESIGN.md](DESIGN.md).

## Hard Invariants

- **Offline-only**: Never add `android.permission.INTERNET`, network clients, analytics, crash reporting, or cloud sync. Only `VIBRATE` and `CAMERA` permissions are allowed.
- **No hardcoded UI strings**: Every user-facing string and content description belongs in `strings.xml` across all supported locales: English (`app/src/main/res/values/`), German (`values-de/`), and Italian (`values-it/`).
- **Layer boundaries**: `domain` does not import `ui.*` or new `android.*` APIs; `ui` does not import `data.dao.*`; ViewModels live in `ui/viewmodel/` and are annotated with `@HiltViewModel`; no `GlobalScope` in production code. Enforced by architecture unit tests.
- **Verify before finishing**: Run `just check` (detekt, Android lint, unit tests) and `just build` on changes.
- **Pre-PR review**: After every implementation run, launch a thorough Opus 5.6 review subagent to check for unnecessary complexity, AI slop, redundant tests/rules, and other issues before opening a PR. Fix valid findings and re-run `just check` and `just build`.
- **Workflow security**: Run `zizmor .` when modifying `.github/workflows/`.

## Development Commands

Use `just` (run `just --list` for all recipes):

- `just check` - Run all checks (`detekt` + `lint` + `test`)
- `just format` - Apply auto-correctable Detekt/ktlint fixes (`./gradlew detektFormat`)
- `just detekt` - Run Detekt static analysis (includes Compose rules)
- `just lint` - Run Android Lint (`devDebug`)
- `just test` - Run unit tests (`devDebug`)
- `just build` - Assemble debug APK (`devDebug`)
- `just install` - Install `devDebug` APK on a connected device
- `just clean` - Clean build artifacts

Single unit test:

```bash
./gradlew :app:testDevDebugUnitTest --tests "com.jodli.coffeeshottimer.data.dao.BeanDaoTest"
```

Build flavors: `dev` (`.dev` suffix) and `prod`. Build types: `debug` (`.debug` suffix) and `release` (minified, signed).

## Package Structure

```
app/src/main/java/com/jodli/coffeeshottimer/
├── data/      # Room entities, DAOs, AppDatabase, repositories, preferences, storage
├── di/        # Hilt modules (DatabaseModule, OnboardingModule, RepositoryModule)
├── domain/    # Use cases (domain/usecase/), domain models, DomainException
└── ui/        # Compose screens, components, navigation, theme, validation, ViewModels
```

- Unit tests: `app/src/test/` (JUnit 4, MockK, coroutines-test, Robolectric).
- Instrumented tests: `app/src/androidTest/` (Compose UI tests, Hilt test runner, Room migration tests).

## Key Patterns & Conventions

- **Database (Room)**: `AppDatabase` uses `exportSchema = true` (schemas in `app/schemas/`), `PRAGMA foreign_keys=ON`, and UUID `String` primary keys. Schema changes require incrementing `@Database(version = ...)`, adding a migration to `AppDatabase.getAllMigrations()`, and updating indexes.
- **DI (Hilt)**: `@HiltAndroidApp` on `CoffeeShotTimerApplication`. Repositories and database instances are `@Singleton`; ViewModels use `@HiltViewModel`.
- **UI State**: ViewModels expose immutable `StateFlow<XxxUiState>` data classes. Screens adapt to orientation (bottom navigation bar in portrait, navigation rail in landscape).
- **Domain rules**: Bean freshness uses a unified 4-21 day window (`Bean.FRESH_MIN_DAYS`..`Bean.FRESH_MAX_DAYS` / `RoastFreshness`). Extraction target window is 25-30 seconds.
- **Accessibility**: Interactive elements need `cd_*` content descriptions in all locales and at least 48dp touch targets for wet-hand use at the espresso machine.

## Adding Common Features

- **New screen**: Create in `ui/screens/`, add `@HiltViewModel` in `ui/viewmodel/`, register route in `ui/navigation/NavigationDestinations.kt` and `AppNavigation.kt`.
- **New use case**: Create in `domain/usecase/`, inject repositories via `@Inject constructor`, return `Result` or `Flow`.

## Releases & Changelog

- Document user-facing changes under `## [Unreleased]` in `CHANGELOG.md`.
- Mark Play Store highlights with `- [*]` so `scripts/extract-whatsnew.sh` picks them up.
- All `whatsnew/whatsnew-*` files must stay within Google Play's 500-character limit (including trailing newline).
