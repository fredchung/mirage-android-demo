# Mirage (22 MB) Vision API Review & Android App Architecture

This guide covers the capabilities and input instruction overrides of Cactus Compute's **Mirage** (`21.6 MB` 2-bit quantized 51.3M-parameter vision model, Cactus runtime `v4.2.2`) and documents the Android Jetpack Compose + CameraX app implemented in [mirage-android-demo](../README.md).

> [!IMPORTANT]
> **Structured Perception vs. Chat Prompts:** Mirage is not an open-ended chat VLM. Instead of spending model capacity and latency on free-form prose instructions, `cactus_describe` accepts **packed RGB pixels** paired with **structured perception controls** (`options` JSON, `language`, and `keywords`), returning a machine-readable scene graph in a single pass.

---

## 1. Mirage Native C ABI & Input Specification

In native applications (including Android NDK via [cactus.h](../app/src/main/cpp/include/cactus.h)), Mirage runs inside the shared Cactus C runtime (`libcactus.a` v4.2.2):

```c
int cactus_load(const unsigned char* cact, unsigned long long n);
int cactus_models(void); // Bitmask: CACTUS_VISION == 4
void cactus_set_threads(int threads);
const char* cactus_last_error(void);

int cactus_describe(
    const unsigned char* rgb, // Contiguous row-major 8-bit RGB (width * height * 3 bytes)
    int width,
    int height,
    const char* options,      // UTF-8 JSON object of perception / form overrides
    const char* language,     // Nullable ISO code: "en", "de", "fr", "es", "it", "nl", "pl"
    const char* keywords,     // Nullable newline-delimited vocabulary bias hints
    char* out,                // NUL-terminated UTF-8 JSON output buffer
    int out_capacity
);
```

### Image Input Pipeline & Engine Behavior
1. **Pixel Format & Orientation**: `cactus_describe` expects upright, row-major 3-channel `uint8` RGB (`width * height * 3` bytes). Internally, Mirage resizes the long side to `512 px` (rounded to multiples of `32`) for its 5-stage HConvGLU + 12-block GQA encoder (`16 × 16` feature cells), while cropping detected text regions directly from the input resolution at `48 px` height across `320 px` overlapping windows for its CTC Latin OCR reader.
2. **Coordinate System**: All output bounding boxes (`[x1, y1, x2, y2]`), center points (`[x, y]`), and segmentation polygon vertices (`[x1, y1, x2, y2, ...]`) use a normalized **`0..1000` integer scale** along each image axis.
3. **Engine Nuances Handled in the App**:
   - **Return Value Semantics**: `cactus_describe` returns the generated token count (`>= 0`) on success rather than byte length; [mirage_jni.cpp](../app/src/main/cpp/mirage_jni.cpp) reads `strlen(out)` from the NUL-terminated output buffer.
   - **Constrained Form Exclusivity**: Supplying `"form"` in `options` switches the pass to structured form extraction (`{"form": ...}`) and omits `"objects"`. When a decision preset is enabled in the app, [`NativeMirageEngine`](../app/src/main/java/com/example/miragedemo/inference/MirageEngine.kt) runs the perception pass and the `form` pass back-to-back and merges them in [`MirageJsonParser`](../app/src/main/java/com/example/miragedemo/inference/MirageJsonParser.kt) so live bounding boxes and decision probabilities appear together.
   - **Score Sanitization**: The 2-bit quantized runtime can occasionally emit bare `-nan` for an object score; [`MirageJsonParser.sanitizeRawJson`](../app/src/main/java/com/example/miragedemo/inference/MirageJsonParser.kt) converts bare non-finite tokens to `null` before JSON parsing.

---

## 2. Supported Input Tweaks & Instruction Overrides

All supported overrides are modeled in [`MirageInputConfig`](../app/src/main/java/com/example/miragedemo/model/MirageOptions.kt) and interactively configurable in [`InferenceTweaksSheet`](../app/src/main/java/com/example/miragedemo/ui/components/InferenceTweaksSheet.kt):

| Category | API Key / Arg | Supported Values & Defaults | Effect on Mirage Inference & App Override UI |
| :--- | :--- | :--- | :--- |
| **Top-N Confidence Filter** | App (`topNConfidenceLimit`) | `1` – `20` (default `Top 4`) | Inline stepper (`Top N Conf`) & slider ranking all recognized objects and OCR regions by descending `score` and rendering only the **highest `N`** (with `< 1 ms` live re-filtering on frozen frames via [`MirageResultFilter`](../app/src/main/java/com/example/miragedemo/inference/MirageResultFilter.kt)). |
| **Live Sampling Rate** | App (`samplingIntervalMs`) | `0 ms` (Max FPS) – `5000 ms` (default `1000 ms` / `1 Hz`) | Inline 1-tap `Rate` pill & slider; `SamplingRateGate` in [`MirageFrameAnalyzer`](../app/src/main/java/com/example/miragedemo/camera/MirageFrameAnalyzer.kt) drops intermediate CameraX `ImageProxy` frames *before* `Bitmap` allocation to save CPU/battery and eliminate box flicker. |
| **Visibility Battery Cutoff** | Lifecycle + `PowerManager` | Automatic (`ON_PAUSE` / `ON_STOP`, `ACTION_SCREEN_OFF`, window visibility) | [`rememberIsAppVisibleAndInteractive`](../app/src/main/java/com/example/miragedemo/ui/util/AppVisibilityObserver.kt) immediately calls `cameraProvider.unbindAll()` and cancels active/queued inference coroutines whenever the app enters the background or the screen turns off. |
| **Perception Sections** | `options.sections` | `["scene", "objects", "regions", "text", "relations", "events", "reasoning"]` (default: all) | Multi-select chips controlling which heads & decoder blocks emit records. Restricting to `["objects"]` maximizes live camera FPS. |
| **Object Payload Fields** | `options.fields` | `["bbox", "score", "mask", "position", "description", "point", "count"]` | Multi-select chips. Omitting `"mask"` skips polygon tracing (~4× smaller JSON) during fast camera movement; enabling `"description"` adds open-vocab attributes (`color`, `shape`, `material`) to box labels. |
| **Segmentation Format** | `options.mask_format` | `"largest"` (default), `"polygons"`, `"merged"`, `"bitmap"` (COCO RLE) | Selector chips shown whenever `"mask"` is active; `"polygons"` and `"largest"` render translucent colored overlays on the Compose canvas. |
| **Decoder Language** | `language` C arg | `"en"`, `"de"`, `"fr"`, `"es"`, `"it"`, `"nl"`, `"pl"` | 7 language chips that translate open-vocabulary object names, attributes, scene descriptions, and reasoning traces live. |
| **Vocabulary Bias** | `keywords` C arg | Newline-separated UTF-8 terms (or `null`) | Domain preset chips (*Desk & Tech*, *Kitchen & Café*, *Street & Signs*, *Labels & Receipts*) plus a custom text box to bias object naming and Latin OCR toward expected terms. |
| **Detection Thresholds** | `conf`, `text_conf` | `0.05` – `0.90` (default `0.35`) | Independent sliders filtering low-confidence object proposals and CTC OCR text crops. |
| **Output Budgets** | `max_objects`, `max_text_lines`, `max_tokens` | `1..64` / `1..32` / `64..768` | Sliders bounding proposal slots and 8-layer decoder length (`192` tokens for low-latency live boxes vs. `512+` for full scene graphs). |
| **Box Suppression** | `nms`, `iou`, `agnostic_nms` | `Boolean`, `0.30..0.90`, `Boolean` | Switches & IoU slider to deduplicate overlapping bounding boxes per class or class-agnostically. |
| **Structured Decisions** | `options.form` (`Mirage.extract`) | Ordered field schema (`enum`, bounded `integer`, `string`, `x-source`) | Built-in presets (*Environment & Lighting*, *Document / Signage Type*, *Bounded Item Counter*) plus a **Custom Choice Enum** editor displaying live selected values and calibrated probabilities (including `"-"` abstention). |
| **Runtime Threading** | `cactus_set_threads` | `0` (auto fast cores), `1`, `2`, `4` | Thread selector controlling native ARM CPU worker parallelism. |

---

## 3. Android App Architecture

```mermaid
flowchart TD
    Vis["AppVisibilityObserver\n(Lifecycle RESUMED + PowerManager + ACTION_SCREEN_OFF)"] -->|"isAppVisible = false\nunbindAll() & cancel jobs"| Viewport
    Perm["CameraPermissionGate\n(Initial / Rationale / Settings Deep-Link / Photo Picker Fallback)"] --> Viewport["CameraPreviewViewport\n(UseCaseGroup + ViewPort + DisplayListener + sensorToViewTransform)"]
    Viewport -->|"KEEP_ONLY_LATEST\nSamplingRateGate + cropRect + Upright Bitmap"| Analyzer["MirageFrameAnalyzer\n(Sampling Cooldown + FrameCoordinateMetadata)"]
    Analyzer --> VM["MirageViewModel\n(StateFlow<MirageUiState> + Generation Guard)"]
    Tweaks["InferenceTweaksContent / Sheet\n(Adaptive Modal or Tablet Side Tab)"] --> VM
    VM --> Engine["NativeMirageEngine\n(Single-Thread Dispatcher)"]
    Engine -->|"UTF-8 ByteArrays + AndroidBitmap_lockPixels"| JNI["libmirage_jni.so (NDK 27 C++17)\n+ Official Cactus 4.2.2 libcactus.a\n+ Bundled 21.6 MB mirage.cact"]
    JNI -->|"Perception JSON + Optional Form JSON"| Parser["MirageJsonParser\n(-nan Sanitizer & Polygon/Form Merger)"]
    Parser --> Filter["MirageResultFilter\n(Top-N Highest Confidence & Relation Pruning)"]
    Filter --> Overlay["DetectionOverlayCanvas + CoordinateMapper\n(Matrix sensorToView Projection, 12-Color Boxes, Masks & Adaptive HUD)"]
```

### Adaptive Multi-Screen & Camera Rotation Design
- **Rotation Alignment ([Android CameraX Guidelines](https://developer.android.com/media/camera/camerax/orientation-rotation))**: `.MainActivity` handles `orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden` without destroying the camera session, while [`CameraPreviewViewport`](../app/src/main/java/com/example/miragedemo/ui/components/CameraPreviewViewport.kt) pairs `Preview` + `ImageAnalysis` via `UseCaseGroup` + `PreviewView.getViewPort(displayRotation)` and monitors `DisplayManager.DisplayListener` + `OnLayoutChangeListener`. Each analyzed frame captures `image.cropRect`, `imageInfo.rotationDegrees`, and `sensorToBufferTransformMatrix` so [`CoordinateMapper`](../app/src/main/java/com/example/miragedemo/ui/util/CoordinateMapper.kt) projects Mirage's `[0..1000]` upright coordinates directly through `PreviewView.sensorToViewTransform`, and `captureGeneration` discards any in-flight pre-rotation frames.
- **3-Tier Adaptive Layout**: [`AdaptiveLayout`](../app/src/main/java/com/example/miragedemo/ui/util/AdaptiveLayout.kt) and [`MirageScreen`](../app/src/main/java/com/example/miragedemo/ui/MirageScreen.kt) switch between full-bleed **Compact Portrait**, split **Compact Landscape** (live camera + side rail), and **Expanded Two-Pane** (rounded camera viewport + tabbed Live Insights & inline Input Tweaks panel on tablets/foldables).

### Key Implementation Files
- **Native Engine & JNI**: [CMakeLists.txt](../app/src/main/cpp/CMakeLists.txt), [mirage_jni.cpp](../app/src/main/cpp/mirage_jni.cpp), [MirageNativeBridge.kt](../app/src/main/java/com/example/miragedemo/inference/MirageNativeBridge.kt), [MirageEngine.kt](../app/src/main/java/com/example/miragedemo/inference/MirageEngine.kt)
- **Weights Provisioning (Offline Bundled + SHA-256 HF Fallback)**: [MirageModelRepository.kt](../app/src/main/java/com/example/miragedemo/data/MirageModelRepository.kt)
- **Domain Models, Input Tweaks, Filtering & JSON Parser**: [MirageModels.kt](../app/src/main/java/com/example/miragedemo/model/MirageModels.kt), [MirageOptions.kt](../app/src/main/java/com/example/miragedemo/model/MirageOptions.kt), [MirageJsonParser.kt](../app/src/main/java/com/example/miragedemo/inference/MirageJsonParser.kt), [MirageResultFilter.kt](../app/src/main/java/com/example/miragedemo/inference/MirageResultFilter.kt)
- **Runtime Permissions, Visibility Battery Cutoff & CameraX Pipeline**: [CameraPermissionGate.kt](../app/src/main/java/com/example/miragedemo/ui/permissions/CameraPermissionGate.kt), [AppVisibilityObserver.kt](../app/src/main/java/com/example/miragedemo/ui/util/AppVisibilityObserver.kt), [MirageFrameAnalyzer.kt](../app/src/main/java/com/example/miragedemo/camera/MirageFrameAnalyzer.kt), [CameraPreviewViewport.kt](../app/src/main/java/com/example/miragedemo/ui/components/CameraPreviewViewport.kt)
- **Adaptive Layout, Multi-Color Overlay, Coordinate Mapping & Compose HUD**: [AdaptiveLayout.kt](../app/src/main/java/com/example/miragedemo/ui/util/AdaptiveLayout.kt), [ObjectColorPalette.kt](../app/src/main/java/com/example/miragedemo/ui/theme/ObjectColorPalette.kt), [CoordinateMapper.kt](../app/src/main/java/com/example/miragedemo/ui/util/CoordinateMapper.kt), [DetectionOverlayCanvas.kt](../app/src/main/java/com/example/miragedemo/ui/components/DetectionOverlayCanvas.kt), [InferenceTweaksSheet.kt](../app/src/main/java/com/example/miragedemo/ui/components/InferenceTweaksSheet.kt), [MirageScreen.kt](../app/src/main/java/com/example/miragedemo/ui/MirageScreen.kt), [MirageViewModel.kt](../app/src/main/java/com/example/miragedemo/ui/MirageViewModel.kt)
