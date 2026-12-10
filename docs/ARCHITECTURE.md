# AnswerAI architecture

MVVM for the app screens, with the long-running work in a foreground service.

```
 MainActivity ── Compose screens (Home / Assistant / Settings) ── MainViewModel
        │                                                            │
        │ MediaProjection consent result                             │ observes
        ▼                                                            ▼
 AssistantService (foreground, type mediaProjection)         AssistantRuntime (StateFlow<AssistantState>)
   ├─ ScreenCaptureManager  MediaProjection → VirtualDisplay → ImageReader        ▲
   ├─ OverlayManager        WindowManager + ComposeView (bubble / panel)          │ updates
   └─ AssistantPipeline ────────────────────────────────────────────────────────┘
        capture → hash → OCR → extract → cache → AI → state
```

## Packages (`com.answerai`)

| Package | Responsibility |
| --- | --- |
| `ui` | Compose screens, theme, `MainViewModel`. |
| `overlay` | Floating window: `OverlayManager` (window, drag, hide-for-capture), `OverlayUi` (Compose), lifecycle owner for Compose in a Service. |
| `capture` | `ScreenCaptureManager`: MediaProjection session, reduced-resolution virtual display, newest-frame access, blank (FLAG_SECURE) detection. |
| `ocr` | `MlKitOcrEngine` (ML Kit, bundled Latin model) and `QuestionExtractor` (pure Kotlin heuristics). |
| `ai` | `AnswerEngine` interface, `GeminiAnswerEngine` (REST), `PromptBuilder`, `AnswerParser`, `AiException`. |
| `service` | `AssistantService`, `AssistantPipeline`, `AssistantRuntime` (shared state). |
| `data` | Models (`ParsedQuestion`, `AiAnswer`, ...) and the LRU `AnswerCache`. |
| `settings` | `AppSettings` and `SettingsRepository` (DataStore; API key encrypted with Android Keystore). |
| `utils` | Frame hashing, text similarity, language hint, screen metrics, key cipher. |

## Pipeline and latency decisions

1. **Capture.** The virtual display is created at max 1600 px on the long edge, so no resize step is needed. `acquireLatestImage()` returns nothing when the screen has not changed; the previous frame is reused and flagged `isNew = false`, so an idle screen costs almost nothing.
2. **Change detection.** A 32x32 gradient hash (`FrameHasher`, ~1000 bits) is compared with the last processed frame. OCR only runs when the distance exceeds a threshold. A changed screen must be stable for one poll (600 ms), or stop producing frames, before it is processed. This avoids reading half-finished transitions. Cells under our own overlay are masked.
3. **OCR.** ML Kit runs on its own executor; the coroutine suspends. Lines inside the overlay rectangle are discarded.
4. **Extraction.** `QuestionExtractor` removes status bar text and UI chrome, groups lines into blocks by gap and text size, picks the largest-text block (bonus for ending in `?`), and treats blocks below it as options.
5. **De-duplication.** `ParsedQuestion.isSameAs` uses Levenshtein similarity so OCR jitter does not trigger a second request. `AnswerCache` (LRU, 100 entries) answers repeated questions instantly. Uncertain answers are never cached.
6. **AI.** One small request with a JSON response schema and `temperature = 0`. One automatic retry for network/5xx errors. 429 sets a cooldown that pauses auto-detection.
7. **Update.** The result is written to `AssistantRuntime`; the overlay and app screens recompose immediately. Processing time is measured from frame grab (or refresh tap) to answer.

### Overlay and its own pixels
MediaProjection captures everything on screen, including our window. On manual refresh the overlay is made invisible, a fresh frame is awaited, then the overlay is restored. During automatic polling the overlay stays visible and its rectangle is masked in hashing and OCR instead, to avoid flicker.

## Lifecycle and failure handling

- `startForeground(..., mediaProjection)` runs before `getMediaProjection()` (required on Android 14+).
- A `MediaProjection.Callback` is registered before creating the virtual display. If the system stops the projection, the service shuts down and the Home screen shows why.
- The service returns `START_NOT_STICKY`. Consent tokens cannot be reused after process death, so the user starts the assistant again.
- Rotation: `onConfigurationChanged` resizes the virtual display and re-clamps the overlay.
- Pipeline and service scopes have exception handlers; failures become a short overlay message with a Retry button.

## Moving the AI behind a backend

Implement `AnswerEngine` against your server and return it from `AppContainer.engine`, or keep `GeminiAnswerEngine` and set `GEMINI_BASE_URL` / the "API base URL" setting to a proxy that mirrors `models/{model}:generateContent`. The proxy holds the real key and can enforce quotas.
