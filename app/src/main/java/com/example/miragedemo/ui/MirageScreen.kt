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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.miragedemo.ui.components.InferenceTweaksSheet
import com.example.miragedemo.ui.permissions.CameraPermissionGate
import com.example.miragedemo.ui.theme.ObjectColorPalette
import com.example.miragedemo.ui.util.ViewportScaleMode
import com.example.miragedemo.ui.util.rememberIsAppVisibleAndInteractive
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun MirageScreen(
    viewModel: MirageViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isAppVisible by rememberIsAppVisibleAndInteractive()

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CameraPermissionGate(
            hasStaticImageOverride = uiState.feedMode != FeedSourceMode.LIVE_CAMERA &&
                uiState.displayedStaticBitmap != null,
            onPickImageClick = launchPhotoPicker,
            onLoadSampleImageClick = viewModel::loadBuiltInDemoScene
        ) {
            val isStaticOrFrozen = uiState.feedMode != FeedSourceMode.LIVE_CAMERA
            val mirrorHorizontally = !isStaticOrFrozen &&
                uiState.lensFacing == CameraSelector.LENS_FACING_FRONT

            Box(modifier = Modifier.fillMaxSize()) {
                // 1. Live CameraX Feed or Frozen/Picked Image Viewport
                CameraPreviewViewport(
                    lensFacing = uiState.lensFacing,
                    isAppVisible = isAppVisible,
                    isLivePaused = isStaticOrFrozen,
                    samplingIntervalMs = uiState.inputConfig.samplingIntervalMs,
                    analysisMaxLongSide = uiState.liveAnalysisMaxLongSide,
                    staticOrFrozenBitmap = uiState.displayedStaticBitmap,
                    onLiveFrameReady = viewModel::onLiveCameraFrame,
                    onCameraError = viewModel::onCameraError,
                    modifier = Modifier.fillMaxSize()
                )

                // 2. Multi-color Object Bounding Boxes, Labels, Masks & OCR Overlay (Top-N filtered)
                DetectionOverlayCanvas(
                    result = uiState.latestResult,
                    scaleMode = if (isStaticOrFrozen) {
                        ViewportScaleMode.FIT_CENTER
                    } else {
                        ViewportScaleMode.FILL_CENTER
                    },
                    mirrorHorizontally = mirrorHorizontally,
                    showMasks = MirageField.MASK in uiState.inputConfig.fields,
                    showOcrBoxes = MirageSection.TEXT in uiState.inputConfig.sections,
                    selectedObjectInstance = uiState.selectedObjectInstance,
                    onSelectObject = { obj -> viewModel.selectObject(obj?.instanceIndex) },
                    modifier = Modifier.fillMaxSize()
                )

                // 3. Top Status & Camera Action Bar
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
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )

                // 4. Bottom Insights Card + Quick Sampling/Top-N Bar + Controls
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

        if (uiState.isTweaksSheetOpen) {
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
            // Quick inline controls for Top-N Confidence Limit & Sampling Rate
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
                        enabled = uiState.inputConfig.topNConfidenceLimit > MirageInputConfig.MIN_TOP_N,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Remove,
                            contentDescription = "Decrease max recognized items",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "Top ${uiState.inputConfig.topNConfidenceLimit} Conf",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1
                    )
                    IconButton(
                        onClick = { onAdjustTopN(1) },
                        enabled = uiState.inputConfig.topNConfidenceLimit < MirageInputConfig.MAX_TOP_N,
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
                        text = "Rate: ${uiState.inputConfig.samplingShortLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }

            // Quick 1-tap input override presets
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MirageTaskPreset.entries
                    .filter { it != MirageTaskPreset.CUSTOM }
                    .forEach { preset ->
                        FilterChip(
                            selected = uiState.inputConfig.activePreset == preset,
                            onClick = { onSelectPreset(preset) },
                            label = { Text(preset.displayLabel, fontSize = 12.sp) }
                        )
                    }
            }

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
                        Text("Live Camera")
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
                        Text(if (isFrozen) "Resume Live" else "Freeze Frame")
                    }
                }

                Button(
                    onClick = onOpenTweaks,
                    modifier = Modifier.weight(1.25f)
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
                    Text("Settings & Tweaks")
                }
            }
        }
    }
}
