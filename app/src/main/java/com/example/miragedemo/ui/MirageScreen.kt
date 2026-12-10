package com.example.miragedemo.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.miragedemo.model.MirageEngineStatus
import com.example.miragedemo.model.MirageField
import com.example.miragedemo.model.MirageFormFieldResult
import com.example.miragedemo.model.MirageInferenceResult
import com.example.miragedemo.model.MirageInputConfig
import com.example.miragedemo.model.MirageObject
import com.example.miragedemo.model.MirageSection
import com.example.miragedemo.model.MirageTaskPreset
import com.example.miragedemo.ui.components.CameraPreviewViewport
import com.example.miragedemo.ui.components.DetectionOverlayCanvas
import com.example.miragedemo.ui.components.InferenceTweaksContent
import com.example.miragedemo.ui.components.InferenceTweaksSheet
import com.example.miragedemo.ui.permissions.CameraPermissionGate
import com.example.miragedemo.ui.theme.ObjectColorPalette
import com.example.miragedemo.ui.util.AdaptiveLayoutMode
import com.example.miragedemo.ui.util.ViewportScaleMode
import com.example.miragedemo.ui.util.computeSidePanelWidthDp
import com.example.miragedemo.ui.util.rememberIsAppVisibleAndInteractive
import com.example.miragedemo.ui.util.resolveAdaptiveLayoutMode
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun MirageScreen(
    viewModel: MirageViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isAppVisible by rememberIsAppVisibleAndInteractive()
    var sensorToViewMatrix by remember { mutableStateOf<FloatArray?>(null) }
    var expandedPanelTab by rememberSaveable { mutableIntStateOf(0) }

    // Immediately pause/resume ViewModel inference jobs when app visibility or screen state changes
    LaunchedEffect(isAppVisible) {
        viewModel.setAppVisible(isAppVisible)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadPickedPhoto(uri)
        }
    }

    val launchPhotoPicker = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val layoutMode = resolveAdaptiveLayoutMode(
            widthDp = maxWidth.value,
            heightDp = maxHeight.value
        )
        val sideWidthDp = computeSidePanelWidthDp(maxWidth.value, layoutMode)

        CameraPermissionGate(
            hasStaticImageOverride = uiState.feedMode != FeedSourceMode.LIVE_CAMERA &&
                uiState.displayedStaticBitmap != null,
            onPickImageClick = launchPhotoPicker,
            onLoadSampleImageClick = viewModel::loadBuiltInDemoScene
        ) {
            val isStaticOrFrozen = uiState.feedMode != FeedSourceMode.LIVE_CAMERA
            val mirrorHorizontally = !isStaticOrFrozen &&
                uiState.lensFacing == CameraSelector.LENS_FACING_FRONT

            when (layoutMode) {
                AdaptiveLayoutMode.COMPACT_PORTRAIT -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        CameraViewportStage(
                            uiState = uiState,
                            isAppVisible = isAppVisible,
                            isStaticOrFrozen = isStaticOrFrozen,
                            mirrorHorizontally = mirrorHorizontally,
                            sensorToViewMatrix = sensorToViewMatrix,
                            captureGenerationProvider = viewModel::currentCaptureGeneration,
                            onLiveFrameReady = viewModel::onLiveCameraFrame,
                            onRotationChanged = viewModel::onViewportOrientationOrCameraChanged,
                            onSensorToViewTransformChanged = { sensorToViewMatrix = it },
                            onCameraError = viewModel::onCameraError,
                            onSelectObject = { obj -> viewModel.selectObject(obj?.instanceIndex) },
                            modifier = Modifier.fillMaxSize()
                        )

                        TopCameraHudBar(
                            uiState = uiState,
                            onSwitchCamera = viewModel::toggleCameraLens,
                            onPickPhoto = launchPhotoPicker,
                            onLoadDemoScene = viewModel::loadBuiltInDemoScene,
                            onToggleRawJson = viewModel::toggleRawJsonExpanded,
                            onRetryEngineLoad = viewModel::initializeEngine,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .displayCutoutPadding()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )

                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            uiState.latestResult?.let { result ->
                                PerceptionSummaryCard(
                                    result = result,
                                    selectedInstance = uiState.selectedObjectInstance,
                                    showRawJson = uiState.isRawJsonExpanded,
                                    onSelectObject = viewModel::selectObject
                                )
                            }

                            BottomControlDeck(
                                uiState = uiState,
                                onSelectPreset = viewModel::applyPreset,
                                onAdjustTopN = viewModel::adjustTopNLimit,
                                onCycleSamplingRate = viewModel::cycleSamplingRate,
                                onToggleFreezeOrResume = viewModel::toggleFreezeLiveFeed,
                                onResumeLiveCamera = viewModel::resumeLiveCamera,
                                onOpenTweaks = { viewModel.setTweaksSheetOpen(true) }
                            )
                        }
                    }
                }

                AdaptiveLayoutMode.COMPACT_LANDSCAPE -> {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .displayCutoutPadding()
                            .navigationBarsPadding()
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            CameraViewportStage(
                                uiState = uiState,
                                isAppVisible = isAppVisible,
                                isStaticOrFrozen = isStaticOrFrozen,
                                mirrorHorizontally = mirrorHorizontally,
                                sensorToViewMatrix = sensorToViewMatrix,
                                captureGenerationProvider = viewModel::currentCaptureGeneration,
                                onLiveFrameReady = viewModel::onLiveCameraFrame,
                                onRotationChanged = viewModel::onViewportOrientationOrCameraChanged,
                                onSensorToViewTransformChanged = { sensorToViewMatrix = it },
                                onCameraError = viewModel::onCameraError,
                                onSelectObject = { obj -> viewModel.selectObject(obj?.instanceIndex) },
                                modifier = Modifier.fillMaxSize()
                            )

                            CompactStatusBadge(
                                uiState = uiState,
                                onLoadDemoScene = viewModel::loadBuiltInDemoScene,
                                onRetryEngineLoad = viewModel::initializeEngine,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .statusBarsPadding()
                                    .padding(10.dp)
                            )
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .width(sideWidthDp.dp)
                                .fillMaxHeight()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .statusBarsPadding()
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SidePanelActionRow(
                                    uiState = uiState,
                                    onPickPhoto = launchPhotoPicker,
                                    onSwitchCamera = viewModel::toggleCameraLens,
                                    onToggleRawJson = viewModel::toggleRawJsonExpanded,
                                    onRetryEngineLoad = viewModel::initializeEngine
                                )

                                TopNAndSamplingControlsRow(
                                    config = uiState.inputConfig,
                                    onAdjustTopN = viewModel::adjustTopNLimit,
                                    onCycleSamplingRate = viewModel::cycleSamplingRate
                                )

                                PresetChipsRow(
                                    activePreset = uiState.inputConfig.activePreset,
                                    onSelectPreset = viewModel::applyPreset
                                )

                                FreezeAndTweaksButtonsRow(
                                    uiState = uiState,
                                    onToggleFreezeOrResume = viewModel::toggleFreezeLiveFeed,
                                    onResumeLiveCamera = viewModel::resumeLiveCamera,
                                    onOpenTweaks = { viewModel.setTweaksSheetOpen(true) }
                                )

                                uiState.latestResult?.let { result ->
                                    PerceptionSummaryCard(
                                        result = result,
                                        selectedInstance = uiState.selectedObjectInstance,
                                        showRawJson = uiState.isRawJsonExpanded,
                                        onSelectObject = viewModel::selectObject
                                    )
                                }
                            }
                        }
                    }
                }

                AdaptiveLayoutMode.EXPANDED_TWO_PANE -> {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .displayCutoutPadding()
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(12.dp)
                                .clip(RoundedCornerShape(24.dp))
                        ) {
                            CameraViewportStage(
                                uiState = uiState,
                                isAppVisible = isAppVisible,
                                isStaticOrFrozen = isStaticOrFrozen,
                                mirrorHorizontally = mirrorHorizontally,
                                sensorToViewMatrix = sensorToViewMatrix,
                                captureGenerationProvider = viewModel::currentCaptureGeneration,
                                onLiveFrameReady = viewModel::onLiveCameraFrame,
                                onRotationChanged = viewModel::onViewportOrientationOrCameraChanged,
                                onSensorToViewTransformChanged = { sensorToViewMatrix = it },
                                onCameraError = viewModel::onCameraError,
                                onSelectObject = { obj -> viewModel.selectObject(obj?.instanceIndex) },
                                modifier = Modifier.fillMaxSize()
                            )

                            TopCameraHudBar(
                                uiState = uiState,
                                onSwitchCamera = viewModel::toggleCameraLens,
                                onPickPhoto = launchPhotoPicker,
                                onLoadDemoScene = viewModel::loadBuiltInDemoScene,
                                onToggleRawJson = viewModel::toggleRawJsonExpanded,
                                onRetryEngineLoad = viewModel::initializeEngine,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(12.dp)
                            )
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
                            modifier = Modifier
                                .width(sideWidthDp.dp)
                                .fillMaxHeight()
                        ) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                TabRow(selectedTabIndex = expandedPanelTab) {
                                    Tab(
                                        selected = expandedPanelTab == 0,
                                        onClick = { expandedPanelTab = 0 },
                                        text = { Text("Live Insights") }
                                    )
                                    Tab(
                                        selected = expandedPanelTab == 1,
                                        onClick = { expandedPanelTab = 1 },
                                        text = { Text("Input Tweaks") }
                                    )
                                }

                                if (expandedPanelTab == 0) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        TopNAndSamplingControlsRow(
                                            config = uiState.inputConfig,
                                            onAdjustTopN = viewModel::adjustTopNLimit,
                                            onCycleSamplingRate = viewModel::cycleSamplingRate
                                        )

                                        PresetChipsRow(
                                            activePreset = uiState.inputConfig.activePreset,
                                            onSelectPreset = viewModel::applyPreset
                                        )

                                        FreezeAndTweaksButtonsRow(
                                            uiState = uiState,
                                            onToggleFreezeOrResume = viewModel::toggleFreezeLiveFeed,
                                            onResumeLiveCamera = viewModel::resumeLiveCamera,
                                            onOpenTweaks = { expandedPanelTab = 1 }
                                        )

                                        HorizontalDivider()

                                        val result = uiState.latestResult
                                        if (result != null) {
                                            PerceptionSummaryCard(
                                                result = result,
                                                selectedInstance = uiState.selectedObjectInstance,
                                                showRawJson = uiState.isRawJsonExpanded,
                                                onSelectObject = viewModel::selectObject
                                            )
                                        } else {
                                            Text(
                                                text = "Waiting for Mirage inference results...",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                } else {
                                    InferenceTweaksContent(
                                        config = uiState.inputConfig,
                                        onConfigChange = viewModel::updateInputConfig,
                                        onApplyPreset = viewModel::applyPreset,
                                        onResetDefaults = viewModel::resetInputConfig,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(16.dp),
                                        includeHeader = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (uiState.isTweaksSheetOpen && layoutMode != AdaptiveLayoutMode.EXPANDED_TWO_PANE) {
            InferenceTweaksSheet(
                config = uiState.inputConfig,
                onConfigChange = viewModel::updateInputConfig,
                onApplyPreset = viewModel::applyPreset,
                onResetDefaults = viewModel::resetInputConfig,
                onDismiss = { viewModel.setTweaksSheetOpen(false) }
            )
        }
    }
}

/**
 * Shared viewport + overlay container keeping [CameraPreviewViewport] and [DetectionOverlayCanvas]
 * as exact-size siblings inside a clipped [Box] across every adaptive screen configuration.
 */
@Composable
private fun CameraViewportStage(
    uiState: MirageUiState,
    isAppVisible: Boolean,
    isStaticOrFrozen: Boolean,
    mirrorHorizontally: Boolean,
    sensorToViewMatrix: FloatArray?,
    captureGenerationProvider: () -> Long,
    onLiveFrameReady: (
        android.graphics.Bitmap,
        com.example.miragedemo.model.FrameCoordinateMetadata,
        Long,
        () -> Unit
    ) -> Unit,
    onRotationChanged: () -> Unit,
    onSensorToViewTransformChanged: (FloatArray?) -> Unit,
    onCameraError: (String) -> Unit,
    onSelectObject: (MirageObject?) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.clipToBounds()) {
        CameraPreviewViewport(
            lensFacing = uiState.lensFacing,
            isAppVisible = isAppVisible,
            isLivePaused = isStaticOrFrozen,
            samplingIntervalMs = uiState.inputConfig.samplingIntervalMs,
            analysisMaxLongSide = uiState.liveAnalysisMaxLongSide,
            captureGenerationProvider = captureGenerationProvider,
            staticOrFrozenBitmap = uiState.displayedStaticBitmap,
            onLiveFrameReady = onLiveFrameReady,
            onRotationChanged = onRotationChanged,
            onSensorToViewTransformChanged = onSensorToViewTransformChanged,
            onCameraError = onCameraError,
            modifier = Modifier.fillMaxSize()
        )

        DetectionOverlayCanvas(
            result = uiState.latestResult,
            isLiveCamera = !isStaticOrFrozen,
            sensorToViewMatrix = sensorToViewMatrix,
            scaleMode = if (isStaticOrFrozen) {
                ViewportScaleMode.FIT_CENTER
            } else {
                ViewportScaleMode.FILL_CENTER
            },
            mirrorHorizontally = mirrorHorizontally,
            showMasks = MirageField.MASK in uiState.inputConfig.fields,
            showOcrBoxes = MirageSection.TEXT in uiState.inputConfig.sections,
            selectedObjectInstance = uiState.selectedObjectInstance,
            onSelectObject = onSelectObject,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun CompactStatusBadge(
    uiState: MirageUiState,
    onLoadDemoScene: () -> Unit,
    onRetryEngineLoad: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            color = Color(0xCC0D151E),
            shape = RoundedCornerShape(14.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val dotColor = when {
                    !uiState.isAppVisible -> Color(0xFF94A3B8)
                    uiState.engineStatus is MirageEngineStatus.Ready -> Color(0xFF34D399)
                    uiState.engineStatus is MirageEngineStatus.Error -> Color(0xFFFF6B6B)
                    else -> Color(0xFFFBBF24)
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape)
                )
                val result = uiState.latestResult
                Text(
                    text = when {
                        !uiState.isAppVisible -> "Paused"
                        uiState.engineStatus is MirageEngineStatus.Error -> "Engine Error"
                        uiState.engineStatus !is MirageEngineStatus.Ready -> "Loading Mirage..."
                        result != null -> "${result.latencyMs} ms · ${result.objects.size + result.textLines.size}/${result.totalRecognizedCount}"
                        else -> "Mirage Ready"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (uiState.engineStatus is MirageEngineStatus.Error) {
                    IconButton(
                        onClick = onRetryEngineLoad,
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Retry",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        uiState.lastErrorBanner?.let { banner ->
            Surface(
                color = Color(0xD9451212),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = banner,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFFD7D7),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(180.dp)
                    )
                    AssistChip(
                        onClick = onLoadDemoScene,
                        label = { Text("Demo Scene", fontSize = 11.sp) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SidePanelActionRow(
    uiState: MirageUiState,
    onPickPhoto: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleRawJson: () -> Unit,
    onRetryEngineLoad: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Mirage (22 MB)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (uiState.engineStatus is MirageEngineStatus.Error) {
                FilledTonalIconButton(
                    onClick = onRetryEngineLoad,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Retry loading Mirage",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            FilledTonalIconButton(
                onClick = onPickPhoto,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = "Pick photo for inference",
                    modifier = Modifier.size(18.dp)
                )
            }
            FilledTonalIconButton(
                onClick = onSwitchCamera,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Cameraswitch,
                    contentDescription = "Switch front/back camera",
                    modifier = Modifier.size(18.dp)
                )
            }
            FilledTonalIconButton(
                onClick = onToggleRawJson,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Code,
                    contentDescription = "Toggle raw Mirage JSON",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun TopCameraHudBar(
    uiState: MirageUiState,
    onSwitchCamera: () -> Unit,
    onPickPhoto: () -> Unit,
    onLoadDemoScene: () -> Unit,
    onToggleRawJson: () -> Unit,
    onRetryEngineLoad: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            color = Color(0xCC0D151E),
            shape = RoundedCornerShape(18.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val dotColor = when {
                            !uiState.isAppVisible -> Color(0xFF94A3B8)
                            uiState.engineStatus is MirageEngineStatus.Ready -> Color(0xFF34D399)
                            uiState.engineStatus is MirageEngineStatus.Error -> Color(0xFFFF6B6B)
                            else -> Color(0xFFFBBF24)
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(dotColor, CircleShape)
                        )
                        Text(
                            text = when {
                                !uiState.isAppVisible -> "Paused (Battery Saver)"
                                uiState.engineStatus is MirageEngineStatus.Ready -> uiState.engineStatus.backendLabel
                                uiState.engineStatus is MirageEngineStatus.ProvisioningWeights -> uiState.engineStatus.message
                                uiState.engineStatus is MirageEngineStatus.LoadingNativeEngine -> "Loading 21.6 MB Mirage into Cactus engine..."
                                uiState.engineStatus is MirageEngineStatus.Error -> "Engine Error: ${uiState.engineStatus.reason}"
                                else -> "Initializing Mirage..."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val result = uiState.latestResult
                    val statsText = buildString {
                        append("Rate: ${uiState.inputConfig.samplingShortLabel}")
                        append(" · Top ${uiState.inputConfig.topNConfidenceLimit}")
                        if (result != null) {
                            val shownCount = result.objects.size + result.textLines.size
                            append(" · ${result.latencyMs} ms")
                            if (result.totalRecognizedCount > shownCount) {
                                append(" · $shownCount/${result.totalRecognizedCount} shown")
                            } else {
                                append(" · $shownCount shown")
                            }
                        }
                        if (uiState.isReanalyzingStatic) {
                            append(" · Running...")
                        }
                    }
                    Text(
                        text = statsText,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFB7C4D1),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (uiState.engineStatus is MirageEngineStatus.Error) {
                        FilledTonalIconButton(
                            onClick = onRetryEngineLoad,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Retry loading Mirage",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    FilledTonalIconButton(
                        onClick = onPickPhoto,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = "Pick photo for inference",
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onSwitchCamera,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cameraswitch,
                            contentDescription = "Switch front/back camera",
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onToggleRawJson,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Code,
                            contentDescription = "Toggle raw Mirage JSON",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Progress bar during first-run weight extraction or download
        val status = uiState.engineStatus
        if (status is MirageEngineStatus.ProvisioningWeights ||
            status is MirageEngineStatus.LoadingNativeEngine
        ) {
            val fraction = (status as? MirageEngineStatus.ProvisioningWeights)?.progressFraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                )
            }
        }

        uiState.lastErrorBanner?.let { banner ->
            Surface(
                color = Color(0xD9451212),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = banner,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFFD7D7),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    AssistChip(
                        onClick = onLoadDemoScene,
                        label = { Text("Try Demo Scene", fontSize = 11.sp) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerceptionSummaryCard(
    result: MirageInferenceResult,
    selectedInstance: Int?,
    showRawJson: Boolean,
    onSelectObject: (Int?) -> Unit
) {
    val colorMap = remember(result.objects) {
        ObjectColorPalette.assignColors(result.objects)
    }
    val selectedObject: MirageObject? = result.objects.firstOrNull {
        it.instanceIndex == selectedInstance
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xD90E1721)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Color-coded object legend chips (sorted highest-confidence first)
            if (result.objects.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    result.objects.forEach { obj ->
                        val style = colorMap[obj.instanceIndex] ?: ObjectColorPalette.palette.first()
                        val isSelected = obj.instanceIndex == selectedInstance
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (isSelected) style.strokeColor.copy(alpha = 0.28f)
                                    else Color(0xFF1A2533)
                                )
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = style.strokeColor,
                                    shape = RoundedCornerShape(999.dp)
                                )
                                .clickable {
                                    onSelectObject(if (isSelected) null else obj.instanceIndex)
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(style.strokeColor, CircleShape)
                            )
                            val scoreText = obj.score?.let { " ${(it * 100f).roundToInt()}%" }.orEmpty()
                            Text(
                                text = "${obj.name}$scoreText",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Detailed ontology inspection when an object box or chip is tapped
            if (selectedObject != null) {
                val relatedTriples = result.relations.filter {
                    it.subjectId == selectedObject.entityId || it.objectId == selectedObject.entityId
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF162230), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Entity #${selectedObject.entityId ?: "-"}: ${selectedObject.name}" +
                            (selectedObject.position?.let { " ($it)" }.orEmpty()),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (selectedObject.attributes.isNotEmpty()) {
                        Text(
                            text = selectedObject.attributes.entries.joinToString(" · ") { "${it.key}: ${it.value}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFD0DCE8)
                        )
                    }
                    if (relatedTriples.isNotEmpty()) {
                        val idToName = result.objects.mapNotNull { o ->
                            o.entityId?.let { id -> id to o.name }
                        }.toMap()
                        Text(
                            text = relatedTriples.joinToString(" | ") { rel ->
                                val sub = idToName[rel.subjectId] ?: "#${rel.subjectId}"
                                val tgt = idToName[rel.objectId] ?: "#${rel.objectId}"
                                "$sub → ${rel.predicate} → $tgt"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            // Scene context + OCR summary line
            if (result.scene.isNotEmpty() || result.textLines.isNotEmpty()) {
                val summaryParts = buildList {
                    if (result.scene.isNotEmpty()) {
                        add("Scene: " + result.scene.entries.take(3).joinToString(", ") { "${it.key}=${it.value}" })
                    }
                    if (result.textLines.isNotEmpty()) {
                        add("OCR: " + result.textLines.joinToString(" · ") { "“${it.text}”" })
                    }
                }
                Text(
                    text = summaryParts.joinToString("  |  "),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFC5D1DE),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Constrained Form / Decision output bars
            if (result.formResults.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    result.formResults.forEach { fieldResult ->
                        DecisionProbabilityRow(fieldResult)
                    }
                }
            }

            // Optional Reasoning Trace
            result.reasoning?.let { trace ->
                Text(
                    text = "Trace: $trace",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF93A5B8),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Expandable raw JSON output viewer
            AnimatedVisibility(visible = showRawJson) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 150.dp)
                        .background(Color(0xFF090F15), RoundedCornerShape(10.dp))
                        .padding(8.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = result.rawJson,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = Color(0xFFA7F3D0)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecisionProbabilityRow(field: MirageFormFieldResult) {
    val topProbs = field.probabilities.entries
        .sortedByDescending { it.value }
        .take(4)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF15222E), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Decision [${field.fieldName}]",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = field.selectedValue ?: "Abstained (-)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.secondary
            )
        }
        if (topProbs.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                topProbs.forEach { (choice, prob) ->
                    Text(
                        text = "$choice ${(prob * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (choice == field.selectedValue) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color(0xFF9FB0C2)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomControlDeck(
    uiState: MirageUiState,
    onSelectPreset: (MirageTaskPreset) -> Unit,
    onAdjustTopN: (Int) -> Unit,
    onCycleSamplingRate: () -> Unit,
    onToggleFreezeOrResume: () -> Unit,
    onResumeLiveCamera: () -> Unit,
    onOpenTweaks: () -> Unit
) {
    Surface(
        color = Color(0xE00D151E),
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TopNAndSamplingControlsRow(
                config = uiState.inputConfig,
                onAdjustTopN = onAdjustTopN,
                onCycleSamplingRate = onCycleSamplingRate
            )

            PresetChipsRow(
                activePreset = uiState.inputConfig.activePreset,
                onSelectPreset = onSelectPreset
            )

            FreezeAndTweaksButtonsRow(
                uiState = uiState,
                onToggleFreezeOrResume = onToggleFreezeOrResume,
                onResumeLiveCamera = onResumeLiveCamera,
                onOpenTweaks = onOpenTweaks
            )
        }
    }
}

@Composable
private fun TopNAndSamplingControlsRow(
    config: MirageInputConfig,
    onAdjustTopN: (Int) -> Unit,
    onCycleSamplingRate: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Top-N Confidence Stepper Pill
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF172432))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = { onAdjustTopN(-1) },
                enabled = config.topNConfidenceLimit > MirageInputConfig.MIN_TOP_N,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Remove,
                    contentDescription = "Decrease max recognized items",
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = "Top ${config.topNConfidenceLimit} Conf",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1
            )
            IconButton(
                onClick = { onAdjustTopN(1) },
                enabled = config.topNConfidenceLimit < MirageInputConfig.MAX_TOP_N,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Increase max recognized items",
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // 1-Tap Sampling Rate Cycle Pill
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF172432))
                .clickable(onClick = onCycleSamplingRate)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Speed,
                contentDescription = "Cycle sampling rate",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Rate: ${config.samplingShortLabel}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PresetChipsRow(
    activePreset: MirageTaskPreset,
    onSelectPreset: (MirageTaskPreset) -> Unit
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MirageTaskPreset.entries
            .filter { it != MirageTaskPreset.CUSTOM }
            .forEach { preset ->
                FilterChip(
                    selected = activePreset == preset,
                    onClick = { onSelectPreset(preset) },
                    label = { Text(preset.displayLabel, fontSize = 12.sp) }
                )
            }
    }
}

@Composable
private fun FreezeAndTweaksButtonsRow(
    uiState: MirageUiState,
    onToggleFreezeOrResume: () -> Unit,
    onResumeLiveCamera: () -> Unit,
    onOpenTweaks: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (uiState.feedMode == FeedSourceMode.STATIC_IMAGE) {
            FilledTonalButton(
                onClick = onResumeLiveCamera,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Videocam,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(end = 4.dp)
                )
                Text("Live Camera", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            val isFrozen = uiState.feedMode == FeedSourceMode.FROZEN_FRAME
            FilledTonalButton(
                onClick = onToggleFreezeOrResume,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (isFrozen) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(end = 4.dp)
                )
                Text(
                    if (isFrozen) "Resume Live" else "Freeze Frame",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Button(
            onClick = onOpenTweaks,
            modifier = Modifier.weight(1.15f)
        ) {
            if (uiState.isReanalyzingStatic) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(16.dp)
                        .padding(end = 6.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(end = 4.dp)
                )
            }
            Text("Tweaks", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
