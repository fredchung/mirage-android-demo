# Mirage Vision Android Demo (21.6 MB On-Device VLM + Detection + OCR + Masks + Decisions)

An Android Jetpack Compose + CameraX application demonstrating **Cactus Compute's Mirage** (`21.6 MB` 2-bit quantized 51.3M-parameter vision model, Cactus runtime `v4.2.2`) for real-time local image inference.

## Key Features

- **Battery-Optimized Visibility & Sampling Architecture**:
  - **Zero-Drain Background & Screen-Off Cutoff**: `rememberIsAppVisibleAndInteractive` monitors Activity `Lifecycle.State.RESUMED`, `PowerManager.isInteractive`, `ACTION_SCREEN_OFF` / `ACTION_SCREEN_ON` broadcasts, and `View.windowVisibility`. Whenever the app moves to the background or the screen turns off, CameraX hardware (`cameraProvider.unbindAll()`) and active/queued Mirage inference coroutines stop immediately and resume automatically when visible again.
  - **Configurable Sampling Rate (`samplingIntervalMs`)**: Defaults to a calm, battery-friendly `1.0s (1 Hz)` cadence (`SamplingRateGate` drops intermediate CameraX `ImageProxy` frames *before* `Bitmap` conversion), adjustable with 1 tap on the main camera bar or via a `0 ms (Max FPS) .. 5.0 s` slider in **Settings & Tweaks**.
  - **Top-N Highest Confidence Filter (`topNConfidenceLimit`)**: Prevents overwhelming bounding box clutter by ranking all recognized objects and OCR regions by descending confidence score and displaying only the **highest `N`** (defaults to `Top 4`, adjustable `1..20` right from the bottom HUD stepper or slider, with instant `< 1 ms` re-filtering on frozen/static frames).
- **Adaptive Multi-Screen Design & Rotation Alignment**:
  - **3-Tier Adaptive Layout**: Automatically adapts between full-bleed **Compact Portrait**, side-by-side **Compact Landscape** (live viewport + compact scrollable rail), and **Expanded Two-Pane** (rounded camera viewport + tabbed **Live Insights** / inline **Input Tweaks** side panel on tablets & unfolded foldables), respecting display cutouts and system bars.
  - **Rotation-Accurate CameraX Viewport & Overlays**: Uses `UseCaseGroup` + `PreviewView.getViewPort(displayRotation)`, `DisplayManager.DisplayListener`, `image.cropRect`, `sensorToBufferTransformMatrix`, and `PreviewView.sensorToViewTransform` so bounding boxes, segmentation polygons, and OCR overlays align 1:1 across 0°/90°/180°/270° rotations, split-screen resizing, and front-camera mirroring without Activity recreation flashes.
- **Live CameraX Viewport**: Lifecycle-bound `PreviewView` + `ImageAnalysis` (`OUTPUT_IMAGE_FORMAT_RGBA_8888`, `STRATEGY_KEEP_ONLY_LATEST`) with front/rear camera switching, **Freeze Frame** inspection, and **Android Photo Picker** / **Built-in Demo Scene** modes.
- **Multi-Color Object Overlays**:
  - Collision-free deterministic 12-color palette (`ObjectColorPalette`) assigning distinct high-contrast colors to recognized objects while maintaining stable colors across live camera frames.
  - Rounded bounding boxes, corner brackets, clamped label pills (`name · attributes · score%`), translucent polygon segmentation masks, and dashed yellow OCR text regions.
  - Tap any bounding box or object legend chip to inspect its Mirage entity ID, attributes (`color`, `shape`, `material`), spatial position, and scene-graph `relations` (`subject → predicate → object`).
- **Native Cactus 4.2.2 C++ JNI Engine**:
  - Links official prebuilt `libcactus.a` (`arm64-v8a` and `armeabi-v7a`) via NDK 27 CMake with 16 KB ELF page alignment (`-Wl,-z,max-page-size=16384`).
  - Bundles `app/src/main/assets/mirage.cact` (`21.6 MB`, SHA-256 `4249a0f7515272ff76b9414bec17d7e7daf84b15b66c7fb4f17fce1e66f9f237`) for 100% offline first-launch operation, with automatic SHA-256-verified Hugging Face download fallback if removed for a slim APK build.
  - Includes an `x86_64` JNI stub + pixel-aware simulator fallback so `x86_64` host emulators install without `INSTALL_FAILED_NO_MATCHING_ABIS`.
- **Interactive Mirage API Input Overrides (`Settings & Tweaks` Bottom Sheet)**:
  1. **Sampling Rate & Top-N Confidence Filter**: `0 ms .. 5000 ms` cadence + `Top 1 .. Top 20` highest-confidence filter.
  2. **Quick Task Presets**: *Fast Boxes*, *Masks + Attrs*, *Boxes + OCR*, *Scene Graph*, *Decide + Boxes*.
  3. **Language Override (`language`)**: `en`, `de`, `fr`, `es`, `it`, `nl`, `pl`.
  4. **Domain Vocabulary Bias (`keywords`)**: Preset domain packs (*Desk & Tech*, *Kitchen & Café*, *Street & Signs*, *Labels & Receipts*) or custom keywords.
  5. **Output Sections (`sections`)**: `objects`, `text`, `scene`, `relations`, `regions`, `events`, `reasoning`.
  6. **Object Fields & Masks (`fields`, `mask_format`)**: `bbox`, `score`, `mask` (`largest`, `polygons`, `merged`, `bitmap`), `description`, `position`, `point`, `count`.
  7. **Thresholds, Budgets & NMS**: `conf`, `text_conf`, `max_objects`, `max_tokens`, `nms`, `iou`, `agnostic_nms`, and CPU worker `threads`.
  8. **Constrained Decision Forms (`options.form` / `Mirage.extract`)**: Built-in `enum` and bounded `integer` schemas or custom user `enum` choices with live probability distributions.

## Build & Test

```bash
# Re-download / verify official Cactus 4.2.2 Android static libraries & 21.6 MB mirage.cact (already present):
./scripts/download_mirage_artifacts.sh

# Run unit tests & build Debug APK:
./gradlew testDebugUnitTest assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`

## Documentation

- [Mirage (22 MB) Vision API Review & Android App Architecture](docs/MIRAGE_API_GUIDE.md) — Native C ABI specification (`cactus_load`, `cactus_describe`), supported input instruction overrides, and Android Compose + CameraX architecture.

