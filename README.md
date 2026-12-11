# AnswerAI

[![Download APK](https://img.shields.io/badge/Download-APK%20for%20Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/BidBex/MentiBetter/raw/main/releases/AnswerAI.apk)

Requires Android 10 or newer. Open the link on your phone, download `AnswerAI.apk` and install it. Android will ask you to allow installs from your browser or file manager the first time ("Install unknown apps"). All versions are on the [Releases page](https://github.com/BidBex/MentiBetter/releases).

An Android floating assistant. It reads the question shown on your screen (with your explicit screen-capture consent), asks Google Gemini for the answer, and shows it in a small draggable window above the current app. The first target is Mentimeter. The pipeline is generic, so other quiz apps work if the question and options are on screen as text.

Kotlin, Jetpack Compose, MediaProjection, ML Kit OCR, Gemini REST API, foreground service, MVVM. Min SDK 29 (Android 10), compile/target SDK 37.

> **Use it responsibly.** Do not use AnswerAI where assistance is not allowed, for example graded tests, exams or competitions with rules against it.

## Features

- Floating overlay: one small line with just the answer (tap it for the explanation), draggable, minimizes to a bubble, refresh and close buttons, loading indicator, adjustable opacity and size.
- Automatic question-change detection (image hash + text similarity), so the same question is never sent twice. Answers are cached.
- Structured Gemini answer (`answer`, `option`, `confidence`, `explanation`). Returns "not sure" instead of guessing.
- Processing time shown for every answer.
- Optional auto-answer (accessibility service): taps the right option or types the answer into the text box, and can press Submit. Off by default. Use the ✓ in the floating window to fill in one answer, or Settings > Auto-answer to do it automatically for confident answers.
- Errors (no network, rate limit, bad key, OCR failure, blank/protected screen) appear as one short line with a Retry button.

## Setup

1. Install Android Studio (current stable) and open this folder. It uses Gradle 9.9 and AGP 9.5 through the wrapper and downloads platform 37.1 on first sync.
2. Get a Gemini API key at <https://aistudio.google.com/apikey>.
3. Configure the key, either:
   - **In the app** (recommended): Settings > Gemini API > paste key > *Save & test*. It is stored encrypted with the Android Keystore.
   - **At build time** for your own debug builds: copy `.env.example` to `.env` (or add the same keys to `local.properties`, or export them as environment variables) and set `GEMINI_API_KEY`. Both files are git-ignored.
4. Run on a device (Android 10+). `./gradlew installDebug` also works.

Configuration keys: `GEMINI_API_KEY`, `GEMINI_MODEL` (default `gemini-3.5-flash-lite`), `GEMINI_BASE_URL` (default Google's `v1beta` endpoint). The model can also be changed in Settings; after a key is saved, the app lists the models your key can use.

> **Security warning.** Any key compiled into an APK (the build-time option) can be extracted by anyone who has the APK. Never ship a build containing your key. For distribution, either let each user enter their own key, or run a small backend that holds the key and point *API base URL* at it. `GeminiAnswerEngine` sits behind the `AnswerEngine` interface so it can be replaced, see [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Using it

1. Open Mentimeter (browser or app) on the question you want.
2. Open AnswerAI, press **Start assistant**.
3. Grant, when asked:
   - **Display over other apps** (`SYSTEM_ALERT_WINDOW`): to draw the floating window. Opens Android's settings page.
   - **Notifications** (Android 13+): the service shows an ongoing notification with Stop / Analyze actions. Optional.
   - **Screen capture**: Android's official consent dialog. It must be accepted every time; Android does not allow remembering it.
   - **Accessibility** (optional, for auto-answer): Home > Auto-answer > Set up. Turn on *AnswerAI auto-answer* in Android's Accessibility settings. On Android 13+ sideloaded apps first need App info > ⋮ > *Allow restricted settings*.
4. Switch to Mentimeter. The overlay shows the answer when a new question appears. Tap the refresh icon to analyze again.

## Releasing

Build a signed APK with a keystore of your own (keep it private and backed up; the same key is needed for every update):

```bash
export ANSWERAI_KEYSTORE=/path/to/release.jks
export ANSWERAI_KEYSTORE_PASSWORD=...
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

Copy it to `releases/AnswerAI.apk` (the download button points there) and attach it to a GitHub Release.

## Build and test

```bash
./gradlew testDebugUnitTest     # unit tests
./gradlew assembleDebug         # debug APK
./gradlew assembleRelease       # release APK (unsigned unless signing env vars are set)
./gradlew lintDebug
```

Unit tests cover question extraction, answer parsing and validation, the Gemini client (against a mock server: headers, schema, 429/403/5xx mapping, model listing), the answer cache, text similarity, language hint and frame hashing.

## Limitations

- **Not verified on a physical device in the development environment.** It was built, linted and unit-tested, but the overlay, MediaProjection capture and live Gemini calls need a real device and a real API key. Please run through the checklist below on your phone.
- **Protected content.** Android delivers black frames for `FLAG_SECURE` windows and DRM video. AnswerAI detects a blank frame and says so. It does not and will not try to bypass this.
- **OCR language.** The bundled ML Kit model recognizes Latin script. Other scripts (Chinese, Japanese, Korean, Devanagari) need the additional ML Kit script dependencies.
- **Layout heuristics.** The question is assumed to be the largest text block with options below it. Unusual layouts (image-only options, options beside the question) can be misread. Questions that depend on images are not supported.
- **Correctness.** Gemini can be wrong. Answers marked low confidence or "not sure" should not be trusted. Opinion/poll questions have no correct answer and are returned as uncertain.
- **Capture lifetime.** The consent token dies with the process, so after Android kills the app you must press Start again.
- **Latency** depends on the network and model. With the default `gemini-3.5-flash-lite` (minimal thinking) a manual refresh typically takes around 1 s; automatic detection adds up to ~0.6 s to wait for the screen to settle. The Assistant tab shows the capture / OCR / AI split.
- **Brief flicker.** The overlay hides for about 0.1 s each time the screen is read, so text behind it is captured too.
- **Auto-answer** finds the option by its text in the accessibility tree (Chrome and most apps expose it) and falls back to tapping where OCR saw it. Custom-drawn quiz apps may not expose a text box, in which case typing fails with a short message. Each question is filled in once, only for high/medium confidence.
- **API key storage.** The in-app key is encrypted, but a rooted device can still read process memory.

## Device test checklist

1. Start without the overlay permission: the rationale dialog appears and opens system settings.
2. Start with a key: screen-capture dialog appears, then the overlay with "Capturing screen…" and a first answer.
3. Drag the overlay, minimize to the bubble, expand, rotate the phone, close it.
4. On a Mentimeter question, check the detected question and options in the *Assistant* tab.
5. Change question: a new answer appears without tapping. Revisit the old question: answer appears as "(cached)".
6. Airplane mode: a short error and Retry. Wrong key: "Gemini rejected the API key".
7. Open a `FLAG_SECURE` app (for example a banking app): "blank or protected" message.

## Project layout

```
app/src/main/java/com/answerai/
  ui/ overlay/ capture/ ocr/ ai/ service/ data/ settings/ utils/
docs/ARCHITECTURE.md
```
