package com.example.miragedemo.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.camera.core.CameraSelector
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.miragedemo.camera.MirageFrameAnalyzer
import com.example.miragedemo.data.MirageModelRepository
import com.example.miragedemo.inference.MirageEngine
import com.example.miragedemo.inference.MirageEngineFactory
import com.example.miragedemo.inference.MirageResultFilter
import com.example.miragedemo.model.FrameCoordinateMetadata
import com.example.miragedemo.model.MirageEngineStatus
import com.example.miragedemo.model.MirageInferenceResult
import com.example.miragedemo.model.MirageInputConfig
import com.example.miragedemo.model.MirageSection
import com.example.miragedemo.model.MirageTaskPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

enum class FeedSourceMode {
    LIVE_CAMERA,
    FROZEN_FRAME,
    STATIC_IMAGE
}

data class MirageUiState(
    val engineStatus: MirageEngineStatus = MirageEngineStatus.Idle,
    val inputConfig: MirageInputConfig = MirageInputConfig(),
    val feedMode: FeedSourceMode = FeedSourceMode.LIVE_CAMERA,
    val isAppVisible: Boolean = true,
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val latestResult: MirageInferenceResult? = null,
    val displayedStaticBitmap: Bitmap? = null,
    val isReanalyzingStatic: Boolean = false,
    val selectedObjectInstance: Int? = null,
    val isTweaksSheetOpen: Boolean = false,
    val isRawJsonExpanded: Boolean = false,
    val lastErrorBanner: String? = null
) {
    /**
     * Adaptive pre-scale target for live camera analysis:
     * higher resolution when OCR (`TEXT`) is enabled so small characters stay legible.
     */
    val liveAnalysisMaxLongSide: Int
        get() = if (MirageSection.TEXT in inputConfig.sections) 896 else 576
}

class MirageViewModel(application: Application) : AndroidViewModel(application) {

    private val modelRepository = MirageModelRepository(application.applicationContext)
    private val engine: MirageEngine = MirageEngineFactory.create()

    private val _uiState = MutableStateFlow(MirageUiState())
    val uiState: StateFlow<MirageUiState> = _uiState.asStateFlow()

    @Volatile
    private var isUserVisibleVolatile: Boolean = true

    // Incremented on every rotation or camera lens change so in-flight pre-rotation frames never
    // overwrite the newly oriented viewport overlays.
    private val captureGeneration = AtomicLong(0L)

    // Retains a copy of the most recently analyzed live camera frame so "Freeze" works instantaneously
    @Volatile
    private var lastLiveFrameCopy: Bitmap? = null

    // Retains unfiltered detections from the latest pass so Top-N slider changes apply instantaneously
    @Volatile
    private var lastUnfilteredResult: MirageInferenceResult? = null

    private var liveInferenceJob: Job? = null
    private var staticInferenceJob: Job? = null

    init {
        initializeEngine()
    }

    fun currentCaptureGeneration(): Long = captureGeneration.get()

    /**
     * Invoked when the display rotation or camera lens changes so stale pre-rotation frames and
     * boxes cannot paint over the rotated camera preview.
     */
    fun onViewportOrientationOrCameraChanged() {
        captureGeneration.incrementAndGet()
        liveInferenceJob?.cancel()
        liveInferenceJob = null
        if (_uiState.value.feedMode == FeedSourceMode.LIVE_CAMERA) {
            lastUnfilteredResult = null
            _uiState.update { state ->
                state.copy(
                    latestResult = null,
                    selectedObjectInstance = null
                )
            }
        }
    }

    /**
     * Updates foreground & screen-interactive visibility.
     * Immediately cancels active/queued inference work when the app enters the background
     * or the device screen turns off to eliminate battery drain.
     */
    fun setAppVisible(visible: Boolean) {
        val wasVisible = isUserVisibleVolatile
        isUserVisibleVolatile = visible
        _uiState.update { state ->
            state.copy(
                isAppVisible = visible,
                isReanalyzingStatic = if (!visible) false else state.isReanalyzingStatic
            )
        }

        if (!visible) {
            liveInferenceJob?.cancel()
            liveInferenceJob = null
            staticInferenceJob?.cancel()
            staticInferenceJob = null
        } else if (!wasVisible) {
            // Re-run static analysis only if user loaded a static photo whose pass was interrupted
            val state = _uiState.value
            if (state.displayedStaticBitmap != null && state.latestResult == null) {
                triggerStaticFrameAnalysis(state.displayedStaticBitmap)
            }
        }
    }

    fun initializeEngine() {
        val currentStatus = _uiState.value.engineStatus
        if (currentStatus is MirageEngineStatus.ProvisioningWeights ||
            currentStatus is MirageEngineStatus.LoadingNativeEngine
        ) {
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    engineStatus = MirageEngineStatus.ProvisioningWeights("Preparing 21.6 MB mirage.cact..."),
                    lastErrorBanner = null
                )
            }

            val weightsResult = modelRepository.ensureModelWeights { msg, progress ->
                _uiState.update { state ->
                    state.copy(
                        engineStatus = MirageEngineStatus.ProvisioningWeights(
                            message = msg,
                            progressFraction = progress
                        )
                    )
                }
            }

            weightsResult.fold(
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            engineStatus = MirageEngineStatus.Error(
                                err.localizedMessage ?: "Failed provisioning mirage.cact"
                            )
                        )
                    }
                },
                onSuccess = { weightsFile ->
                    _uiState.update {
                        it.copy(engineStatus = MirageEngineStatus.LoadingNativeEngine)
                    }
                    val sizeMb = weightsFile.length() / (1024f * 1024f)
                    val loadResult = engine.initialize(
                        weightsFile = weightsFile,
                        cpuThreads = _uiState.value.inputConfig.cpuThreads
                    )
                    loadResult.fold(
                        onFailure = { err ->
                            _uiState.update {
                                it.copy(
                                    engineStatus = MirageEngineStatus.Error(
                                        err.localizedMessage ?: "Native Mirage load failed"
                                    )
                                )
                            }
                        },
                        onSuccess = {
                            _uiState.update {
                                it.copy(
                                    engineStatus = MirageEngineStatus.Ready(
                                        backendLabel = engine.backendLabel,
                                        weightsSizeMb = sizeMb,
                                        isNativeHardwareEngine = engine.isNativeHardwareEngine
                                    )
                                )
                            }
                            if (isUserVisibleVolatile) {
                                _uiState.value.displayedStaticBitmap?.let { bmp ->
                                    triggerStaticFrameAnalysis(bmp)
                                }
                            }
                        }
                    )
                }
            )
        }
    }

    /**
     * Invoked by CameraX [MirageFrameAnalyzer] for each non-dropped, rate-throttled upright frame.
     */
    fun onLiveCameraFrame(
        uprightBitmap: Bitmap,
        frameMetadata: FrameCoordinateMetadata,
        frameGeneration: Long,
        onComplete: () -> Unit
    ) {
        val stateSnapshot = _uiState.value
        if (!isUserVisibleVolatile ||
            frameGeneration != captureGeneration.get() ||
            stateSnapshot.feedMode != FeedSourceMode.LIVE_CAMERA ||
            stateSnapshot.engineStatus !is MirageEngineStatus.Ready
        ) {
            if (!uprightBitmap.isRecycled) uprightBitmap.recycle()
            onComplete()
            return
        }

        liveInferenceJob = viewModelScope.launch {
            var transferredOwnership = false
            try {
                val activeConfig = _uiState.value.inputConfig
                val result = engine.analyze(
                    bitmap = uprightBitmap,
                    config = activeConfig,
                    frameCoordinates = frameMetadata
                )
                result.fold(
                    onSuccess = { unfilteredResult ->
                        if (frameGeneration != captureGeneration.get()) {
                            return@fold
                        }
                        // Keep latest frame snapshot for seamless "Freeze Frame" inspection
                        val previous = lastLiveFrameCopy
                        lastLiveFrameCopy = uprightBitmap
                        transferredOwnership = true
                        if (previous != null &&
                            previous !== _uiState.value.displayedStaticBitmap &&
                            !previous.isRecycled
                        ) {
                            previous.recycle()
                        }

                        if (isUserVisibleVolatile && _uiState.value.feedMode == FeedSourceMode.LIVE_CAMERA) {
                            lastUnfilteredResult = unfilteredResult
                            val latestTopN = _uiState.value.inputConfig.topNConfidenceLimit
                            val filtered = MirageResultFilter.filterTopNByConfidence(
                                result = unfilteredResult,
                                topN = latestTopN
                            )
                            _uiState.update { current ->
                                val keptSelection = current.selectedObjectInstance?.takeIf { sel ->
                                    filtered.objects.any { it.instanceIndex == sel }
                                }
                                current.copy(
                                    latestResult = filtered,
                                    selectedObjectInstance = keptSelection,
                                    lastErrorBanner = null
                                )
                            }
                        }
                    },
                    onFailure = { err ->
                        if (frameGeneration == captureGeneration.get()) {
                            _uiState.update { current ->
                                current.copy(lastErrorBanner = err.localizedMessage)
                            }
                        }
                    }
                )
            } finally {
                if (!transferredOwnership && !uprightBitmap.isRecycled) {
                    uprightBitmap.recycle()
                }
                onComplete()
            }
        }
    }

    fun toggleFreezeLiveFeed() {
        val current = _uiState.value
        when (current.feedMode) {
            FeedSourceMode.LIVE_CAMERA -> {
                val snapshot = lastLiveFrameCopy?.takeIf { !it.isRecycled }
                    ?.copy(Bitmap.Config.ARGB_8888, false)
                if (snapshot != null) {
                    _uiState.update {
                        it.copy(
                            feedMode = FeedSourceMode.FROZEN_FRAME,
                            displayedStaticBitmap = snapshot
                        )
                    }
                }
            }

            FeedSourceMode.FROZEN_FRAME, FeedSourceMode.STATIC_IMAGE -> {
                resumeLiveCamera()
            }
        }
    }

    fun resumeLiveCamera() {
        staticInferenceJob?.cancel()
        _uiState.update { state ->
            state.copy(
                feedMode = FeedSourceMode.LIVE_CAMERA,
                displayedStaticBitmap = null,
                isReanalyzingStatic = false,
                selectedObjectInstance = null,
                lastErrorBanner = null
            )
        }
    }

    fun toggleCameraLens() {
        captureGeneration.incrementAndGet()
        liveInferenceJob?.cancel()
        liveInferenceJob = null
        lastUnfilteredResult = null
        _uiState.update { state ->
            val nextLens = if (state.lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            state.copy(
                feedMode = FeedSourceMode.LIVE_CAMERA,
                displayedStaticBitmap = null,
                lensFacing = nextLens,
                latestResult = null,
                selectedObjectInstance = null
            )
        }
    }

    fun onCameraError(message: String) {
        _uiState.update { it.copy(lastErrorBanner = message) }
    }

    fun clearCameraError() {
        _uiState.update { current ->
            if (current.lastErrorBanner != null) current.copy(lastErrorBanner = null) else current
        }
    }

    fun updateInputConfig(newConfig: MirageInputConfig) {
        val oldConfig = _uiState.value.inputConfig
        val clampedConfig = newConfig.copy(
            topNConfidenceLimit = newConfig.topNConfidenceLimit.coerceIn(
                MirageInputConfig.MIN_TOP_N,
                MirageInputConfig.MAX_TOP_N
            ),
            samplingIntervalMs = newConfig.samplingIntervalMs.coerceIn(
                MirageInputConfig.MIN_SAMPLING_MS,
                MirageInputConfig.MAX_SAMPLING_MS
            )
        )

        val reFiltered = lastUnfilteredResult?.let { unfiltered ->
            MirageResultFilter.filterTopNByConfidence(
                result = unfiltered,
                topN = clampedConfig.topNConfidenceLimit
            )
        }

        _uiState.update { current ->
            val updatedResult = reFiltered ?: current.latestResult
            val validSelection = current.selectedObjectInstance?.takeIf { sel ->
                updatedResult?.objects?.any { it.instanceIndex == sel } == true
            }
            current.copy(
                inputConfig = clampedConfig,
                latestResult = updatedResult,
                selectedObjectInstance = validSelection
            )
        }

        // Only re-run native Mirage inference on static/frozen frames if native model options changed
        if (!clampedConfig.hasSameNativeInferenceInputs(oldConfig) && isUserVisibleVolatile) {
            _uiState.value.displayedStaticBitmap?.let { bmp ->
                triggerStaticFrameAnalysis(bmp)
            }
        }
    }

    fun adjustTopNLimit(delta: Int) {
        val current = _uiState.value.inputConfig
        val nextTopN = (current.topNConfidenceLimit + delta).coerceIn(
            MirageInputConfig.MIN_TOP_N,
            MirageInputConfig.MAX_TOP_N
        )
        if (nextTopN != current.topNConfidenceLimit) {
            updateInputConfig(current.copy(topNConfidenceLimit = nextTopN))
        }
    }

    fun cycleSamplingRate() {
        val current = _uiState.value.inputConfig
        updateInputConfig(
            current.copy(samplingIntervalMs = current.nextSamplingPresetIntervalMs())
        )
    }

    fun applyPreset(preset: MirageTaskPreset) {
        val updated = MirageInputConfig.fromPreset(preset, _uiState.value.inputConfig)
        updateInputConfig(updated)
    }

    fun resetInputConfig() {
        updateInputConfig(MirageInputConfig())
    }

    fun selectObject(instanceIndex: Int?) {
        _uiState.update { it.copy(selectedObjectInstance = instanceIndex) }
    }

    fun setTweaksSheetOpen(open: Boolean) {
        _uiState.update { it.copy(isTweaksSheetOpen = open) }
    }

    fun toggleRawJsonExpanded() {
        _uiState.update { it.copy(isRawJsonExpanded = !it.isRawJsonExpanded) }
    }

    /**
     * Decodes a photo selected via Android's system Photo Picker (`PickVisualMedia`, zero permissions)
     * and runs Mirage inference on it.
     */
    fun loadPickedPhoto(uri: Uri) {
        viewModelScope.launch {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val context = getApplication<Application>().applicationContext
                    val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val source = ImageDecoder.createSource(context.contentResolver, uri)
                        ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            decoder.isMutableRequired = false
                        }
                    } else {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream)
                        } ?: error("Unable to open selected image stream")
                    }
                    MirageFrameAnalyzer.downscaleIfNeeded(raw, maxLongSide = 1024)
                }
            }

            decoded.fold(
                onSuccess = { bitmap ->
                    _uiState.update {
                        it.copy(
                            feedMode = FeedSourceMode.STATIC_IMAGE,
                            displayedStaticBitmap = bitmap,
                            selectedObjectInstance = null,
                            lastErrorBanner = null
                        )
                    }
                    triggerStaticFrameAnalysis(bitmap)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(lastErrorBanner = err.localizedMessage ?: "Failed decoding selected photo")
                    }
                }
            )
        }
    }

    /**
     * Generates a crisp multi-object + OCR synthetic scene (a red octagonal STOP sign on a pole
     * beside a wooden table with a blue mug) so users can test real Mirage 22 MB inference even
     * on headless emulators without a camera or gallery photos.
     */
    fun loadBuiltInDemoScene() {
        viewModelScope.launch {
            val demoBitmap = withContext(Dispatchers.Default) {
                createSyntheticStopSignAndMugScene()
            }
            _uiState.update {
                it.copy(
                    feedMode = FeedSourceMode.STATIC_IMAGE,
                    displayedStaticBitmap = demoBitmap,
                    selectedObjectInstance = null,
                    lastErrorBanner = null
                )
            }
            triggerStaticFrameAnalysis(demoBitmap)
        }
    }

    private fun triggerStaticFrameAnalysis(bitmap: Bitmap) {
        if (!isUserVisibleVolatile || _uiState.value.engineStatus !is MirageEngineStatus.Ready) return

        staticInferenceJob?.cancel()
        staticInferenceJob = viewModelScope.launch {
            _uiState.update { it.copy(isReanalyzingStatic = true, lastErrorBanner = null) }
            val activeConfig = _uiState.value.inputConfig
            val result = engine.analyze(bitmap, activeConfig)
            result.fold(
                onSuccess = { unfilteredParsed ->
                    lastUnfilteredResult = unfilteredParsed
                    val filtered = MirageResultFilter.filterTopNByConfidence(
                        result = unfilteredParsed,
                        topN = _uiState.value.inputConfig.topNConfidenceLimit
                    )
                    _uiState.update {
                        it.copy(
                            latestResult = filtered,
                            isReanalyzingStatic = false
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isReanalyzingStatic = false,
                            lastErrorBanner = err.localizedMessage
                        )
                    }
                }
            )
        }
    }

    private fun createSyntheticStopSignAndMugScene(): Bitmap {
        val w = 768
        val h = 768
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Sky & ground background
        paint.color = Color.rgb(186, 219, 247)
        canvas.drawRect(0f, 0f, w.toFloat(), h * 0.68f, paint)
        paint.color = Color.rgb(122, 158, 112)
        canvas.drawRect(0f, h * 0.68f, w.toFloat(), h.toFloat(), paint)

        // Metal pole
        paint.color = Color.rgb(58, 63, 70)
        canvas.drawRect(226f, 340f, 254f, 740f, paint)

        // Red octagonal STOP sign + white border
        fun octagonPath(cx: Float, cy: Float, radius: Float): Path {
            val p = Path()
            for (i in 0 until 8) {
                val angle = Math.toRadians(22.5 + i * 45.0)
                val px = cx + (radius * kotlin.math.cos(angle)).toFloat()
                val py = cy + (radius * kotlin.math.sin(angle)).toFloat()
                if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
            }
            p.close()
            return p
        }

        paint.color = Color.WHITE
        canvas.drawPath(octagonPath(240f, 230f, 134f), paint)
        paint.color = Color.rgb(212, 32, 38)
        canvas.drawPath(octagonPath(240f, 230f, 122f), paint)

        // "STOP" text for Mirage's CTC OCR head
        paint.color = Color.WHITE
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 66f
        canvas.drawText("STOP", 240f, 254f, paint)

        // Wooden table on right
        paint.color = Color.rgb(156, 104, 62)
        canvas.drawRoundRect(RectF(410f, 540f, 720f, 580f), 10f, 10f, paint)
        canvas.drawRect(445f, 580f, 475f, 740f, paint)
        canvas.drawRect(655f, 580f, 685f, 740f, paint)

        // Blue ceramic mug + handle on table
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 16f
        paint.color = Color.rgb(37, 99, 235)
        canvas.drawArc(RectF(595f, 430f, 650f, 515f), -90f, 180f, false, paint)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(500f, 405f, 612f, 540f), 14f, 14f, paint)

        return bmp
    }
}
