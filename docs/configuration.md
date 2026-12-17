# Configuration

All plugin settings are located in **Settings / Preferences -> Tools -> A-Complete** (`dev.bykhovtsov.acomplete.settings.ACompleteConfigurable`).

---

## Credential & State Storage

- **API Key (`ACompleteCredentials`)**: Stored securely in the operating system credential store via IntelliJ `PasswordSafe` under subsystem `"AComplete"` and key `"OpenRouterApiKey"`.
- **Non-Sensitive Settings (`ACompleteSettings`)**: Persisted via `PersistentStateComponent<ACompleteSettings.State>` in `ACompletePluginSettings.xml`.
  - Legacy `State.apiKey` values from older versions are automatically migrated to `PasswordSafe` on `loadState` and cleared from XML.

---

## Settings Reference (`ACompleteSettings.State`)

### OpenRouter / AI Configuration
| Setting Field | UI Label | Default | Notes |
|---|---|---|---|
| *(PasswordSafe)* | **API Key** | *Empty* | Required for generation; validated via **Test Connection** |
| `model` | **Model** | `~anthropic/claude-haiku-latest` | Editable combo box; populated via `/models` and cached in `cachedModels` |
| `apiBaseUrl` | **API Base URL** | `https://openrouter.ai/api/v1` | Supports OpenRouter or any OpenAI-compatible base/endpoint URL |
| `timeoutSeconds` | **Timeout (seconds)** | `60` | Clamped to `1..300` in UI (`apply()`) |

### Visual Indication & Stealth Mode
| Setting Field | UI Label | Type / Values | Default | Notes |
|---|---|---|---|---|
| `normalFeedbackMode` | **Normal mode visual indication** | `VisualFeedbackMode` (`SILENT`, `STATUS_BAR`, `PROGRESS_BAR`) | `PROGRESS_BAR` | Controls progress/error reporting for `GenerateCodeAction` |
| `stealthFeedbackMode` | **Stealth mode visual indication** | `VisualFeedbackMode` (`SILENT`, `STATUS_BAR`, `PROGRESS_BAR`) | `SILENT` | Controls progress/error reporting for `StealthGenerateAction` |
| `stealthPromptHandling` | **Stealth prompt comment handling** | `PromptCommentHandling` (`MANUAL_DELETE`, `AUTO_DELETE`) | `MANUAL_DELETE` | Keep prompt with tracked `RangeMarker` vs delete prompt immediately on trigger |

### C / C++ Header Context
| Setting Field | UI Label | Default | Notes |
|---|---|---|---|
| `includeHeadersEnabled` | **Include C/C++ header files into context** | `true` | Master toggle for `#include` resolution |
| `headerSearchDepthPreset` | **Exploration depth** | `3 (3 levels deep)` | Presets: `0 (Off)`, `1 (Direct headers only)`, `3 (3 levels deep)`, `inf (Entire project)`, `Custom` |
| `customHeaderSearchDepth` | **Custom depth** | `5` | Used when preset is `Custom`; clamped to `1..1000` in UI |
| `includeQuoteHeaders` | **Local headers (`#include "..."`)** | `true` | Resolves relative to current file first |
| `includeAngleHeaders` | **System/project headers (`#include <...>`)** | `true` | Resolves within project include roots |

### Additional Behavior
| Setting Field | UI Label | Default | Notes |
|---|---|---|---|
| `moveCaretAfterFinished` | **Move to caret** | `false` | Moves caret to the end of inserted code and scrolls to caret |

---

## Keymap (`$default`)

| Shortcut | Keystroke | Action ID | Behavior |
|---|---|---|---|
| `Ctrl+Alt+\` | `control alt BACK_SLASH` | `dev.bykhovtsov.acomplete.actions.GenerateCodeAction` | Flushes active stealth buffer if present; otherwise generates code normally |
| `Ctrl+Alt+Shift+\` | `control alt shift BACK_SLASH` | `dev.bykhovtsov.acomplete.stealth.StealthGenerateAction` | Starts stealth generation, or cancels an active stealth session in the editor |
| `Ctrl+Alt+Shift+Z` | `control alt shift Z` | `dev.bykhovtsov.acomplete.stealth.StealthBypassAction` | Pauses stealth auto-typing so keys type normally everywhere |
| `Ctrl+Alt+Shift+X` | `control alt shift X` | `dev.bykhovtsov.acomplete.stealth.StealthResumeAction` | Re-enables stealth auto-typing at the tracked insertion point |
