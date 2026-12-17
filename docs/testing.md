# Testing & Mutation Coverage

This document covers unit testing, mutation testing with PITest, and CI verification policies for **A-Complete**.

---

## Running Tests

```bash
./gradlew test
```

Tests are written with **JUnit 4** (`libs.junit` = `4.13.2`) under `src/test/kotlin/dev/bykhovtsov/acomplete/`.

### Test Suites & Helpers
- `ACompleteBundleTest` — message bundle resolution (`ACompleteBundle`)
- `ACompleteCredentialsTest` — `PasswordSafe` credential read/write/clear/presence checks
- `ACompleteServiceTest` — end-to-end service orchestration, validation errors, model fetching/caching
- `ACompleteSettingsTest` — default state values (including `VisualFeedbackMode` & `PromptCommentHandling`), `getEffectiveDepth()` presets/custom/disabled logic, cached models state
- `CHeaderResolverTest` — `#include` directive extraction (quotes, angles, comments), C/C++ extension detection, BFS header resolution
- `CodeCleaningUtilsTest` — markdown code fence stripping and single/multi-line indentation alignment
- `EditorContextExtractorTest` — line/selection prompt extraction, base indentation, header and mention integration
- `FileMentionResolverTest` — `@file:` / `@` mention parsing, quoted paths, trailing punctuation, MIME/type classification, text & binary attachment resolution
- `OpenRouterClientTest` — endpoint/models URL resolution, Chat Completions & Responses API parsing, error extraction, model sorting, HTTP handling
- `ProjectFileUtilsTest` — recursive project file discovery and ignored/excluded directory filtering
- `PromptBuilderTest` — system instruction rules and user prompt assembly with headers and text/binary mentions
- `StealthBufferTest` — LF normalization, character consumption, remaining flush, step-back behavior
- `StealthPromptPlannerTest` — manual vs auto-delete prompt planning and buffer formatting without leading blank lines
- `StealthSessionCoreTest` — session phase transitions, caret/selection/bypass guards, external deletion step-back, status bar text formatting
- `StealthPlatformIntegrationTest` — headless IntelliJ `BasePlatformTestCase` integration tests verifying real editor typing, `ActionPlan`, `Enter`, `Backspace`, `Ctrl+Y`, and stealth flush
- `TestPlatformFakes.kt` — headless test doubles/fakes for IntelliJ Platform APIs (`Application`, `Project`, `Editor`, `Document`, `VirtualFile`, `PasswordSafe`)

---

## Mutation Testing (PITest)

```bash
./gradlew pitest
```

### Gradle Configuration (`build.gradle.kts`)
- **Gradle plugin**: `info.solidsoft.pitest` (`1.19.0`) with `pitestVersion.set("1.22.1")`
- **Targets**: `targetClasses` = `dev.bykhovtsov.acomplete.*`, `targetTests` = `dev.bykhovtsov.acomplete.*Test` (excluding `StealthPlatformIntegrationTest`, which boots the heavy platform fixture)
- **Threshold**: `mutationThreshold.set(75)` (**`>= 75%` mutation coverage required**)
- **Execution & Reports**: `threads = 4`, `useClasspathFile = true`, `timestampedReports = false`, `HTML` & `XML` reports written to `build/reports/pitest/`
- **IntelliJ Platform wiring**: `PitestTask` appends `intellijPlatformClasspath` and `intellijPlatformTestClasspath` to `additionalClasspath` and marks `:pitest` `notCompatibleWithConfigurationCache` (so `./gradlew test` keeps Gradle configuration cache enabled)
- **Exclusions (`excludedClasses`)** — limited to Swing / IDE UI glue classes that are not headless unit-test targets:
  - `dev.bykhovtsov.acomplete.settings.ACompleteConfigurable*`
  - `dev.bykhovtsov.acomplete.notification.ACompleteNotifier*`
  - `dev.bykhovtsov.acomplete.mention.FileMentionCompletionContributor*`
  - `dev.bykhovtsov.acomplete.mention.FileMentionTypedHandler*`
  - `dev.bykhovtsov.acomplete.actions.GenerateCodeAction*`
  - `dev.bykhovtsov.acomplete.stealth.StealthSessionManager*`
  - `dev.bykhovtsov.acomplete.stealth.StealthStatusBarWidget*`
  - `dev.bykhovtsov.acomplete.stealth.StealthTypedActionHandler*`
  - `dev.bykhovtsov.acomplete.stealth.StealthEnterHandler*`
  - `dev.bykhovtsov.acomplete.stealth.StealthGenerateAction*`
  - `dev.bykhovtsov.acomplete.stealth.StealthBypassAction*`
  - `dev.bykhovtsov.acomplete.stealth.StealthResumeAction*`
  - Pure domain/core logic (services, resolvers, prompt builder, HTTP client, settings state, utilities, and pure stealth core classes `StealthBuffer*`, `StealthPromptPlanner*`, `PromptDeletionPlan*`, `StealthSessionCore*`) remains covered by mutation testing.

### Mandatory Policy
- **Local verification**: Before finishing any task/work, `./gradlew pitest` **MUST** be run locally and achieve **`>= 75%`** mutation coverage.
- **No PITest in CI**: Mutation testing is **local-only** and must **NOT** be added to `.github/workflows/ci.yml`.

---

## CI Workflows

### `.github/workflows/ci.yml`
- **`test`** (on push to `dev`, PR to `master`): Sets up JDK 25 (Temurin) and runs `./gradlew test`.
- **`verify-pr`** (on PR to `master`): Checks that `version=` in `gradle.properties` is strictly greater than the latest `v*` git tag, then runs `./gradlew verifyPlugin`.

### `.github/workflows/release.yml`
- **`release`** (on push to `master`): Verifies the `v<version>` tag does not already exist, runs `./gradlew buildPlugin`, and publishes `build/distributions/*.zip` as a GitHub Release.
