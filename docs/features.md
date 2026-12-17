# Features

Overview of user-facing features in **A-Complete**.

---

## 1. Instant Code Generation

- Triggered via **Ctrl+Alt+\\** (`control alt BACK_SLASH`), **Code -> Generate... -> A-Complete: Generate Code**, or the editor context menu.
- If the current editor already has an active stealth buffer with remaining text, pressing **Ctrl+Alt+\\** immediately flushes/inserts the remaining buffer at the tracked marker position and completes the stealth session.
- Otherwise, reads the active selection or the current line under the caret as the prompt.
- Preserves the prompt line's indentation across single-line and multi-line generated snippets (`CodeCleaningUtils.applyIndentation`).
- Automatically strips accidental markdown code fences (` ```lang ... ``` `) returned by LLMs (`CodeCleaningUtils.cleanGeneratedCode`).
- Tracks the insertion point with an IntelliJ `RangeMarker` and inserts code in a single atomic `WriteCommandAction`.

---

## 2. Stealth Typing Mode

Implemented in `dev.bykhovtsov.acomplete.stealth`:

- **Trigger / Cancel (`Ctrl+Alt+Shift+\`)**:
  - Starts silent background generation for the current line or selected prompt (`StealthGenerateAction`).
  - Pressing `Ctrl+Alt+Shift+\` again while an active stealth session exists in the editor (either `GENERATING` or `READY` with a buffer) cancels and clears the session prematurely.
- **Prompt Comment Handling (`PromptCommentHandling`)**:
  - `MANUAL_DELETE` *(default)*: Leaves the prompt comment untouched and places a `RangeMarker` at the insertion spot so manually deleting the prompt keeps the marker aligned.
  - `AUTO_DELETE`: Remembers the insertion offset and immediately deletes the prompt line or selected prompt text before starting generation, stripping leading blank lines and avoiding duplicate indentation (`StealthPromptPlanner`).
- **Character-by-Character Auto-Typing**:
  - `StealthTypedActionHandler` and `StealthEnterHandler` intercept printable keystrokes and Enter **only** when `!isBypassed`, there is no selection, the caret is exactly at the tracked `RangeMarker` offset, and the `StealthBuffer` still has remaining characters.
  - Each keypress inserts the next character from the buffer (including `\n` and indentation spaces/tabs) and advances the document offset and buffer index by 1.
  - Typing elsewhere in the document behaves normally; `RangeMarker`s track edits automatically, and moving the caret back to the end of the already-typed stealth text resumes auto-typing from where it left off.
  - Deleting backward from the tracked position inside the typed stealth prefix steps the buffer index back (`StealthSessionCore.onExternalDeletion`).
  - Typing the final character automatically completes and clears the stealth session.
- **Bypass & Resume**:
  - `Ctrl+Alt+Shift+Z` (`StealthBypassAction`): Pauses stealth auto-typing so keys type normally everywhere.
  - `Ctrl+Alt+Shift+X` (`StealthResumeAction`): Re-enables stealth auto-typing at the tracked insertion point.
- **Flush Remaining (`Ctrl+Alt+\`)**:
  - Pressing `GenerateCodeAction` while a stealth buffer is `READY` immediately inserts all remaining characters and clears the session.

---

## 3. Configurable Visual Indication (`VisualFeedbackMode`)

Both Normal mode (`normalFeedbackMode`, default `PROGRESS_BAR`) and Stealth mode (`stealthFeedbackMode`, default `SILENT`) can independently choose any of the three feedback modes:

- `SILENT`: Runs on a pooled background thread with `EmptyProgressIndicator`; no progress bar, status bar text, or balloon notifications/errors.
- `STATUS_BAR`: Runs silently in the background while displaying minimal status text via `StealthStatusBarWidgetFactory` (`AC: Generating...`, `AC: Stealth (N)`, `AC: Paused (N)`, `AC: Paused`, `AC: Error`) with no progress bar or balloon popups.
- `PROGRESS_BAR`: Runs as `Task.Backgroundable` with IDE progress bar and native balloon notifications (`ACompleteNotifier`).

---

## 4. `@file` Context Mentions

Implemented in `dev.bykhovtsov.acomplete.mention`:

- **Auto-popup & Completion**: Typing `@` inside a comment triggers `FileMentionTypedHandler` -> `AutoPopupController`, and `FileMentionCompletionContributor` suggests project files discovered by `ProjectFileUtils.listProjectFiles` (ignoring VCS/build directories such as `.git`, `.idea`, `.gradle`, `build`, `out`, `target`, `dist`, `node_modules`, `.venv`, `venv`, `__pycache__`, and excluded roots).
- **Mention Formats**:
  - `@file:path/to/file.ext` or `@file:"path with spaces.ext"` (explicit; throws an error if missing).
  - `@path/to/file.ext` (secondary lookup if the path contains `.` or `/` and resolves to an existing file).
- **Supported File Types (`MentionedFileType`)**:
  - `TEXT`: UTF-8 / open-editor text content embedded directly in the user prompt under `Referenced Files:`.
  - `IMAGE` (`png`, `jpg`, `jpeg`, `gif`, `webp`, `svg`, `bmp`, `ico`, `tiff`, `tif`): Base64-encoded as `data:<mime>;base64,...` and attached as OpenAI/OpenRouter `image_url` content parts.
  - `PDF` (`pdf`): Base64-encoded as `data:application/pdf;base64,...` and attached alongside the prompt.
  - `UNSUPPORTED`: Other binary files raise an informative error (`action.error.file.unsupported`).

---

## 5. C / C++ `#include` Header Context

Implemented in `dev.bykhovtsov.acomplete.header.CHeaderResolver`:

- Activates automatically for C/C++ source and header extensions (`c`, `h`, `cpp`, `hpp`, `cc`, `hh`, `cxx`, `hxx`, `c++`, `h++`, `tpp`, `inl`, `ipp`, `ixx`, `cu`, `cuh`).
- Ignores `#include` directives inside `//` line comments and `/* ... */` block comments.
- Performs breadth-first transitive header discovery up to the configured depth (`getEffectiveDepth()`):
  - `IncludeType.QUOTE` (`#include "..."`): searches relative to the current file's directory first, then project include roots (`contentRoots`, `contentSourceRoots`, project dir, and `include`/`includes`/`inc`/`headers`/`src` subdirectories), then recursively across content roots.
  - `IncludeType.ANGLE` (`#include <...>`): searches project include roots (and project-wide suffix match when `/` is present), skipping system headers like `<stdio.h>` unless present in project roots.

---

## 6. OpenRouter & OpenAI-Compatible API Support

Implemented in `dev.bykhovtsov.acomplete.client.OpenRouterClient`:

- Uses Java `HttpClient` with HTTP/2 and configurable request timeout.
- **Endpoint resolution (`resolveEndpointUrl`)**: appends `/chat/completions` unless the configured URL already ends with `/chat/completions` or `/responses`.
- **Dual response parser (`parseResponseText`)**: extracts text from both standard OpenAI Chat Completions (`choices[0].message.content`) and OpenRouter Responses API (`output[].content[]` with `type == "output_text"`).
- **Dynamic model discovery (`fetchAvailableModels` / `parseModelsList`)**: queries `/models`, sorts models newest-first by `created` timestamp (tie-broken by `id`), and caches them in `ACompleteSettings`.
- **Connection testing (`testConnection`)**: sends a minimal `ping` request (`maxTokens = 5`, `temperature = 0.0`, 10s timeout) and reports latency in milliseconds or error details.
