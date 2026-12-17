# AGENTS.md

Instructions and conventions for AI coding agents and contributors working on **A-Complete** (an IntelliJ Platform Kotlin plugin).

For detailed project documentation, architecture, features, configuration, and testing guides, see [DOCS.md](./DOCS.md).

---

## Project Overview

- **Plugin ID**: `dev.bykhovtsov.acomplete`
- **Language / Toolchain**: Kotlin (`2.4.0`), JVM toolchain **JDK 25**
- **Platform**: IntelliJ Platform (`intellijIdea("2026.2.4")`, IntelliJ Platform Gradle Plugin `2.20.1`)
- **Test Framework**: JUnit 4 (`junit:junit:4.13.2`) + IntelliJ Platform `TestFrameworkType.Platform`
- **Main Package**: `dev.bykhovtsov.acomplete`

---

## Build, Test, and Verification Commands

Use the Gradle wrapper from the repository root (`./gradlew` on Unix/macOS, `gradlew.bat` on Windows):

| Command | Purpose |
|---|---|
| `./gradlew test` | Compile and run all unit and platform tests |
| `./gradlew pitest` | Run PITest mutation testing locally (must pass `>= 75%` mutation coverage) |
| `./gradlew verifyPlugin` | Run IntelliJ Platform plugin verification |
| `./gradlew buildPlugin` | Build the installable plugin distribution ZIP under `build/distributions/` |
| `./gradlew runIde` | Launch a sandbox IntelliJ IDEA instance with the plugin installed |

---

## Mandatory Mutation Testing Rule

1. **Before finishing any task or work**, you **MUST** run mutation testing locally:
   ```bash
   ./gradlew pitest
   ```
2. **Mutation coverage MUST be `>= 75%`** (enforced by PITest `mutationThreshold`). Fix missing tests or weak assertions until the threshold passes.
3. **Do NOT add mutation testing (`pitest`) to CI.** `.github/workflows/ci.yml` must remain limited to `./gradlew test` and `./gradlew verifyPlugin`.

---

## Coding & Architecture Conventions

### 1. Package Organization (`src/main/kotlin/dev/bykhovtsov/acomplete/`)
- `actions/` — IntelliJ `AnAction` entry points (e.g., `GenerateCodeAction`)
- `client/` & `client/model/` — HTTP/2 client (`OpenRouterClient`) and Gson DTOs (`OpenRouterDto.kt`)
- `header/` — C/C++ `#include` BFS resolver (`CHeaderResolver`, `HeaderFileContext`, `IncludeDirective`, `IncludeType`)
- `mention/` — `@file` completion, auto-popup, and multimodal file resolution (`FileMentionResolver`, `FileMentionCompletionContributor`, `FileMentionTypedHandler`, `ProjectFileUtils`)
- `notification/` — Native IDE balloon notifications (`ACompleteNotifier`)
- `prompt/` — System instruction and user prompt assembly (`PromptBuilder`)
- `service/` — Application-level orchestration (`ACompleteService`)
- `settings/` — `PersistentStateComponent` (`ACompleteSettings`, `VisualFeedbackMode`, `PromptCommentHandling`), `PasswordSafe` credentials (`ACompleteCredentials`), and Settings UI (`ACompleteConfigurable`)
- `stealth/` — Pure stealth buffer/session core (`StealthBuffer`, `StealthPromptPlanner`, `PromptDeletionPlan`, `StealthSessionCore`) and IDE integration (`StealthSessionManager`, `StealthGenerateAction`, `StealthBypassAction`, `StealthResumeAction`, `StealthTypedActionHandler`, `StealthEnterHandler`, `StealthStatusBarWidgetFactory`)
- `util/` — Context extraction (`EditorContextExtractor`), code cleaning/indentation (`CodeCleaningUtils`), localization (`ACompleteBundle`)

### 2. IntelliJ Platform Threading, Editor, and PSI Rules
- **Action updates**: Override `getActionUpdateThread()` to return `ActionUpdateThread.BGT`.
- **Background work & cancellation**: Run network/LLM work off the EDT (e.g. `Task.Backgroundable` or pooled threads) and check `ProgressIndicator.checkCanceled()` / propagate `ProcessCanceledException`.
- **Document writes**: Dispatch document modifications to the EDT (`ApplicationManager.getApplication().invokeLater(...)`) and wrap edits in `WriteCommandAction.runWriteCommandAction(...)` so changes are atomic and undoable.
- **Insertion tracking**: Use `RangeMarker` to track insertion offsets safely across asynchronous generation and user edits; dispose markers when no longer needed.
- **Read actions**: Wrap VFS/PSI/Document reads off the EDT in `ApplicationManager.getApplication().runReadAction(...)`.

### 3. Security & Localization
- **Never** store API keys or secrets in plaintext `PersistentStateComponent` fields, logs, tests, or comments. Use `ACompleteCredentials` (`PasswordSafe`).
- **Never** hardcode user-facing UI or error strings in Kotlin files; add keys to `src/main/resources/messages/ACompleteBundle.properties` and read via `ACompleteBundle.message(...)`.

### 4. Testing Conventions & Pure Core Separation
- Keep pure domain/business logic (prompt building, markdown/indentation cleaning, directive/mention parsing, HTTP payload/response parsing, stealth buffer/session state) decoupled from IntelliJ UI/Swing/Editor wrappers.
- Place JUnit 4 tests under `src/test/kotlin/dev/bykhovtsov/acomplete/`.
- When modifying `master` via PR, remember `.github/workflows/ci.yml` (`verify-pr`) requires bumping `version=` in `gradle.properties` above the latest `v*` git tag.
