# Architecture

This document describes the module structure, execution pipeline, and IntelliJ Platform patterns used by **A-Complete**.

---

## Package Layout

Source code lives under `src/main/kotlin/dev/bykhovtsov/acomplete/`:

```text
src/main/kotlin/dev/bykhovtsov/acomplete/
├── actions/
│   └── GenerateCodeAction.kt              # Ctrl+Alt+\ action: flushes stealth buffer or runs normal generation
├── client/
│   ├── OpenRouterClient.kt                # Java HttpClient (HTTP/2), cancellation polling, endpoint/model parsing
│   └── model/
│       └── OpenRouterDto.kt               # Gson DTOs for Chat Completions, Responses API, Models, and Attachments
├── header/
│   ├── CHeaderResolver.kt                 # BFS #include resolver for C/C++ files
│   ├── HeaderFileContext.kt               # Resolved header metadata + text content
│   ├── IncludeDirective.kt                # Parsed #include path and type
│   └── IncludeType.kt                     # QUOTE ("...") vs ANGLE (<...>)
├── mention/
│   ├── FileMentionCompletionContributor.kt # @file completion inside comments
│   ├── FileMentionResolver.kt             # @file / @path parsing, VFS lookup, Base64 encoding for images/PDFs
│   ├── FileMentionTypedHandler.kt         # Auto-popup trigger when typing '@' in comments
│   ├── MentionedFile.kt                   # Resolved mention model
│   ├── MentionedFileType.kt               # TEXT, IMAGE, PDF, UNSUPPORTED
│   └── ProjectFileUtils.kt                # Recursive project file listing with ignored dirs
├── notification/
│   └── ACompleteNotifier.kt               # Balloon notifications ("A-Complete" group)
├── prompt/
│   └── PromptBuilder.kt                   # System instruction and structured user prompt builder
├── service/
│   └── ACompleteService.kt                # @Service(APP) coordinating credentials, prompt, client, cleaning
├── settings/
│   ├── ACompleteConfigurable.kt           # Kotlin UI DSL v2 settings panel (Tools -> A-Complete)
│   ├── ACompleteCredentials.kt            # PasswordSafe OS keychain wrapper
│   └── ACompleteSettings.kt               # PersistentStateComponent + VisualFeedbackMode & PromptCommentHandling enums
├── stealth/
│   ├── StealthActions.kt                  # StealthGenerateAction, StealthBypassAction, StealthResumeAction
│   ├── StealthBuffer.kt                   # Pure character buffer with LF line-ending normalization
│   ├── StealthEnterHandler.kt             # EnterHandlerDelegate (order="first") for stealth newline insertion
│   ├── StealthPromptPlanner.kt            # Pure prompt deletion planning & buffer formatting
│   ├── StealthSessionCore.kt              # Pure state machine (IDLE / GENERATING / READY) & offset/backspace tracking
│   ├── StealthSessionManager.kt           # @Service(APP) managing per-editor RangeMarkers, DocumentListeners & feedback
│   ├── StealthStatusBarWidgetFactory.kt   # Status bar widget ("dev.bykhovtsov.acomplete.stealth.StatusBarWidget")
│   └── StealthTypedActionHandler.kt       # TypedActionHandlerEx (editorTypedHandler, order="last") intercepting printable keys
└── util/
    ├── ACompleteBundle.kt                 # DynamicBundle for messages.ACompleteBundle
    ├── CodeCleaningUtils.kt               # Markdown fence stripping & relative indentation alignment
    └── EditorContextExtractor.kt          # Prompt, selection/line extraction, headers & mentions gathering
```

---

## Standard Generation Pipeline

1. **Action Trigger (`GenerateCodeAction`)**
   - `getActionUpdateThread()` returns `ActionUpdateThread.BGT`.
   - `update()` enables the action only when a project, editor, and writable document are present.
   - `actionPerformed()` delegates to `StealthSessionManager.flushStealthBufferIfActive(project, editor)` first: if the current editor has an active stealth buffer with remaining characters, it flushes the remainder atomically and clears the session; otherwise it cancels any non-ready stealth session and runs normal generation.
   - Checks `ACompleteCredentials.hasApiKey()` and reports missing key or context/prompt validation failures via `StealthSessionManager.reportValidationFailure(...)` according to `normalFeedbackMode`.
2. **Context Extraction (`EditorContextExtractor.extractContext`)**
   - If text is selected: uses `selectionModel.selectedText?.trim()` as prompt and `selectionModel.selectionEnd` as `insertionOffset`.
   - Otherwise: extracts the current line text as prompt and the line end offset as `insertionOffset`.
   - Computes `baseIndentation` (leading spaces/tabs on the target line) and captures `document.text` as `surroundingCode`.
   - For C/C++ extensions (`CHeaderResolver.isCSourceOrHeader`), resolves `#include` headers via `CHeaderResolver.resolveHeaders`.
   - Resolves `@file:` / `@` mentions in the prompt via `FileMentionResolver.resolveMentions`.
3. **Insertion Tracking (`RangeMarker`)**
   - Creates a `RangeMarker` at `context.insertionOffset` (`isGreedyToRight = true`) so concurrent document edits do not misplace generated code.
4. **Background Execution (`StealthSessionManager.runGenerationWithFeedback` -> `ACompleteService.generateCode`)**
   - Executes according to `VisualFeedbackMode`:
     - `PROGRESS_BAR`: `Task.Backgroundable` with progress bar and balloon notifications.
     - `STATUS_BAR`: pooled thread + `EmptyProgressIndicator` + status bar updates (`AC: Generating...` / `AC: Error`).
     - `SILENT`: pooled thread + `EmptyProgressIndicator` with zero UI popups or progress indicators.
   - Builds `PromptBuilder.SYSTEM_INSTRUCTION` and `PromptBuilder.buildUserPrompt(context)`.
   - Converts `IMAGE` and `PDF` mentions with `base64DataUrl` into `FileAttachment` objects.
   - Sends the request through `OpenRouterClient.sendCompletion`, polling `ProgressIndicator.isCanceled` every 30 ms.
   - Strips markdown fences (`CodeCleaningUtils.cleanGeneratedCode`) and aligns indentation (`CodeCleaningUtils.applyIndentation`).
5. **Document Insertion**
   - Dispatches to EDT via `ApplicationManager.getApplication().invokeLater(..., ModalityState.defaultModalityState())`.
   - Inserts text inside `WriteCommandAction.runWriteCommandAction` (group `"AComplete"`) for single-step Undo.
   - Optionally moves the caret to the end of the inserted code when `moveCaretAfterFinished` is enabled.

---

## Stealth Mode Architecture

Stealth mode separates pure domain logic from IntelliJ editor glue:

- **Pure Core (`StealthBuffer`, `StealthPromptPlanner`, `StealthSessionCore`)**:
  - `StealthBuffer` normalizes `\r\n` / `\r` to `\n` so every character maps 1:1 to IntelliJ `Document` offsets, and supports `consumeNext()`, `consumeRemaining()`, and `stepBack()`.
  - `StealthPromptPlanner` computes `PromptDeletionPlan` for `PromptCommentHandling.MANUAL_DELETE` vs `PromptCommentHandling.AUTO_DELETE` and formats the stealth buffer (`formatStealthBufferText`) to avoid unwanted leading blank lines or duplicated indentation.
  - `StealthSessionCore` tracks `StealthSessionPhase` (`IDLE`, `GENERATING`, `READY`), `originOffset`, `trackedOffset`, `isBypassed`, `shouldInterceptTyping(caretOffset, hasSelection)`, `nextStealthChar(...)`, `flushRemaining()`, and `onExternalDeletion(...)` (stepping the buffer index back on Backspace inside the typed stealth prefix).
- **IDE Integration (`StealthSessionManager`, handlers, widget)**:
  - `StealthSessionManager` stores per-editor sessions keyed by `Editor`, maintains `RangeMarker`s (`originMarker` and `insertionMarker`) synchronized with `StealthSessionCore`, and listens to `DocumentListener` changes so edits elsewhere in the file shift the tracked markers automatically.
  - `StealthTypedActionHandler` (`TypedActionHandlerEx`, `editorTypedHandler` with `order="last"`) and `StealthEnterHandler` (`EnterHandlerDelegate`, `order="first"`) intercept printable keys (including zero-latency `beforeExecute` `ActionPlan` preview) and Enter before lookup/inline-completion/language handlers when `caretOffset == trackedOffset`, `!isBypassed`, and `!hasSelection`.
  - If the prompt line is deleted via `Ctrl+Y` before stealth typing begins (`typedCount == 0`), `StealthSessionManager` re-anchors `originMarker` and `insertionMarker` at the deletion offset rather than cancelling the session.

---

## Plugin Extension Points (`plugin.xml`)

Registered in `src/main/resources/META-INF/plugin.xml`:
- `notificationGroup`: `id="A-Complete"`, `displayType="BALLOON"`
- `applicationService`: `ACompleteSettings`, `ACompleteService`, `StealthSessionManager`
- `applicationConfigurable`: `ACompleteConfigurable` under `parentId="tools"`
- `completion.contributor`: `FileMentionCompletionContributor` (`language="any"`)
- `editorTypedHandler`: `StealthTypedActionHandler` (`order="last"`)
- `typedHandler`: `FileMentionTypedHandler`
- `enterHandlerDelegate`: `StealthEnterHandler` (`order="first"`)
- `statusBarWidgetFactory`: `StealthStatusBarWidgetFactory` (`id="dev.bykhovtsov.acomplete.stealth.StatusBarWidget"`)
- `actions` (bound in `$default` keymap):
  - `GenerateCodeAction` (`control alt BACK_SLASH`, in `GenerateGroup` and `EditorPopupMenu`)
  - `StealthGenerateAction` (`control alt shift BACK_SLASH`, in `GenerateGroup` and `EditorPopupMenu`)
  - `StealthBypassAction` (`control alt shift Z`)
  - `StealthResumeAction` (`control alt shift X`)
