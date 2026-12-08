package com.example.miragedemo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miragedemo.model.MirageDecisionPreset
import com.example.miragedemo.model.MirageField
import com.example.miragedemo.model.MirageInputConfig
import com.example.miragedemo.model.MirageKeywordPreset
import com.example.miragedemo.model.MirageLanguage
import com.example.miragedemo.model.MirageMaskFormat
import com.example.miragedemo.model.MirageSamplingPreset
import com.example.miragedemo.model.MirageSection
import com.example.miragedemo.model.MirageTaskPreset
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Interactive Material 3 Bottom Sheet exposing:
 * - Battery & overlay declutter controls: Sampling Rate (`samplingIntervalMs`) &
 *   Max Recognized Items ranked by Highest Confidence (`topNConfidenceLimit`)
 * - Task presets
 * - Output `sections` (`objects`, `text`, `scene`, `relations`, `regions`, `events`, `reasoning`)
 * - Object `fields` (`bbox`, `score`, `mask`, `description`, `position`, `point`, `count`) & `mask_format`
 * - Decoder `language` (`en`, `de`, `fr`, `es`, `it`, `nl`, `pl`)
 * - Domain vocabulary `keywords` hints
 * - Confidence floors (`conf`, `text_conf`), proposal/token budgets (`max_objects`, `max_tokens`), `nms` & `iou`
 * - Constrained decision `form` schemas (`Mirage.extract` / `options.form`)
 * - Live preview of the generated `cactus_describe` C ABI JSON payload
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InferenceTweaksSheet(
    config: MirageInputConfig,
    onConfigChange: (MirageInputConfig) -> Unit,
    onApplyPreset: (MirageTaskPreset) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Mirage Settings & Input Overrides",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Control sampling cadence, Top-N box limit, and Mirage perception options.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = onResetDefaults) {
                    Text("Reset")
                }
            }

            // 1. Sampling Rate & Top-N Highest Confidence Controls
            SectionHeader(
                title = "1. Sampling Rate & Top-N Confidence Filter",
                subtitle = "Reduce overlay clutter and save battery (inference also auto-stops in background or when screen is off)"
            )

            LabeledSlider(
                label = "Max Recognized Items (Highest Confidence Top-N)",
                valueText = "Top ${config.topNConfidenceLimit}",
                value = config.topNConfidenceLimit.toFloat(),
                valueRange = MirageInputConfig.MIN_TOP_N.toFloat()..MirageInputConfig.MAX_TOP_N.toFloat(),
                onValueChange = {
                    onConfigChange(config.copy(topNConfidenceLimit = it.roundToInt()))
                }
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1, 2, 3, 4, 6, 10, 15, 20).forEach { count ->
                    FilterChip(
                        selected = config.topNConfidenceLimit == count,
                        onClick = { onConfigChange(config.copy(topNConfidenceLimit = count)) },
                        label = { Text("Top $count") }
                    )
                }
            }

            LabeledSlider(
                label = "Live Sampling Rate / Interval",
                valueText = config.samplingDetailLabel,
                value = config.samplingIntervalMs.toFloat(),
                valueRange = MirageInputConfig.MIN_SAMPLING_MS.toFloat()..MirageInputConfig.MAX_SAMPLING_MS.toFloat(),
                onValueChange = { rawMs ->
                    // Snap to clean 250 ms increments
                    val snapped = ((rawMs / 250f).roundToInt() * 250L)
                        .coerceIn(MirageInputConfig.MIN_SAMPLING_MS, MirageInputConfig.MAX_SAMPLING_MS)
                    onConfigChange(config.copy(samplingIntervalMs = snapped))
                }
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MirageSamplingPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = config.samplingIntervalMs == preset.intervalMs,
                        onClick = {
                            onConfigChange(config.copy(samplingIntervalMs = preset.intervalMs))
                        },
                        label = { Text(preset.shortLabel) }
                    )
                }
            }

            HorizontalDivider()

            // 2. Quick Presets
            SectionHeader(
                title = "2. Quick Profiles",
                subtitle = "One-tap profiles tuning latency vs. semantic richness (keeps your Top-N & rate)"
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MirageTaskPreset.entries
                    .filter { it != MirageTaskPreset.CUSTOM }
                    .forEach { preset ->
                        FilterChip(
                            selected = config.activePreset == preset,
                            onClick = { onApplyPreset(preset) },
                            label = { Text(preset.displayLabel) }
                        )
                    }
            }

            HorizontalDivider()

            // 3. Language Override
            SectionHeader(
                title = "3. Output Language (language)",
                subtitle = "Steers Mirage's 8-layer decoder across 7 supported languages"
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MirageLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = config.language == lang,
                        onClick = {
                            onConfigChange(
                                config.copy(
                                    activePreset = MirageTaskPreset.CUSTOM,
                                    language = lang
                                )
                            )
                        },
                        label = { Text(lang.displayLabel) }
                    )
                }
            }

            HorizontalDivider()

            // 4. Domain Vocabulary Keywords
            SectionHeader(
                title = "4. Vocabulary Bias (keywords)",
                subtitle = "Newline-delimited domain terms passed to cactus_describe to bias object & OCR decoding"
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MirageKeywordPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = config.keywordsInput.trim() == preset.keywordsText,
                        onClick = {
                            onConfigChange(
                                config.copy(
                                    activePreset = MirageTaskPreset.CUSTOM,
                                    keywordsInput = preset.keywordsText
                                )
                            )
                        },
                        label = { Text(preset.displayLabel) }
                    )
                }
            }
            OutlinedTextField(
                value = config.keywordsInput,
                onValueChange = {
                    onConfigChange(
                        config.copy(
                            activePreset = MirageTaskPreset.CUSTOM,
                            keywordsInput = it
                        )
                    )
                },
                label = { Text("Custom keywords (comma or newline separated)") },
                placeholder = { Text("e.g. espresso mug, badge, Mechanical Keyboard") },
                singleLine = false,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            HorizontalDivider()

            // 5. Sections & Fields
            SectionHeader(
                title = "5. Perception Sections (sections)",
                subtitle = "Choose which structured record sections Mirage computes in its forward pass"
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MirageSection.entries.forEach { section ->
                    val selected = section in config.sections
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val updated = if (selected && config.sections.size > 1) {
                                config.sections - section
                            } else {
                                config.sections + section
                            }
                            onConfigChange(
                                config.copy(
                                    activePreset = MirageTaskPreset.CUSTOM,
                                    sections = updated
                                )
                            )
                        },
                        label = { Text(section.displayLabel) }
                    )
                }
            }

            SectionHeader(
                title = "6. Object Fields & Segmentation Masks (fields / mask_format)",
                subtitle = "Omit 'Segmentation Mask' during live camera motion for higher FPS"
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MirageField.entries.forEach { field ->
                    val selected = field in config.fields
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val updated = if (selected && config.fields.size > 1) {
                                config.fields - field
                            } else {
                                config.fields + field
                            }
                            onConfigChange(
                                config.copy(
                                    activePreset = MirageTaskPreset.CUSTOM,
                                    fields = updated
                                )
                            )
                        },
                        label = { Text(field.displayLabel) }
                    )
                }
            }

            if (MirageField.MASK in config.fields) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    MirageMaskFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = config.maskFormat == fmt,
                            onClick = {
                                onConfigChange(
                                    config.copy(
                                        activePreset = MirageTaskPreset.CUSTOM,
                                        maskFormat = fmt
                                    )
                                )
                            },
                            label = { Text(fmt.displayLabel) }
                        )
                    }
                }
            }

            HorizontalDivider()

            // 7. Thresholds, Budgets, NMS & Threads
            SectionHeader(
                title = "7. Minimum Confidence Floor, Budgets & NMS",
                subtitle = "Fine-tune minimum confidence cutoffs, native proposal pool size, box suppression, and CPU threads"
            )

            LabeledSlider(
                label = "Minimum Object Confidence Floor (conf)",
                valueText = String.format(Locale.US, "%.2f", config.objectConfidence),
                value = config.objectConfidence,
                valueRange = 0.05f..0.90f,
                onValueChange = {
                    onConfigChange(
                        config.copy(
                            activePreset = MirageTaskPreset.CUSTOM,
                            objectConfidence = it
                        )
                    )
                }
            )

            if (MirageSection.TEXT in config.sections) {
                LabeledSlider(
                    label = "Minimum OCR Text Confidence Floor (text_conf)",
                    valueText = String.format(Locale.US, "%.2f", config.textConfidence),
                    value = config.textConfidence,
                    valueRange = 0.05f..0.90f,
                    onValueChange = {
                        onConfigChange(
                            config.copy(
                                activePreset = MirageTaskPreset.CUSTOM,
                                textConfidence = it
                            )
                        )
                    }
                )
            }

            LabeledSlider(
                label = "Native Candidate Pool Budget (max_objects)",
                valueText = config.maxObjects.toString(),
                value = config.maxObjects.toFloat(),
                valueRange = 1f..64f,
                onValueChange = {
                    onConfigChange(
                        config.copy(
                            activePreset = MirageTaskPreset.CUSTOM,
                            maxObjects = it.roundToInt()
                        )
                    )
                }
            )

            LabeledSlider(
                label = "Decoder Token Budget (max_tokens)",
                valueText = config.maxTokens.toString(),
                value = config.maxTokens.toFloat(),
                valueRange = 64f..768f,
                onValueChange = {
                    onConfigChange(
                        config.copy(
                            activePreset = MirageTaskPreset.CUSTOM,
                            maxTokens = ((it / 32f).roundToInt() * 32).coerceIn(64, 768)
                        )
                    )
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Non-Maximum Suppression (nms)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Suppress overlapping boxes per object label",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.nmsEnabled,
                    onCheckedChange = {
                        onConfigChange(
                            config.copy(
                                activePreset = MirageTaskPreset.CUSTOM,
                                nmsEnabled = it
                            )
                        )
                    }
                )
            }

            if (config.nmsEnabled) {
                LabeledSlider(
                    label = "NMS IoU Threshold (iou)",
                    valueText = String.format(Locale.US, "%.2f", config.nmsIou),
                    value = config.nmsIou,
                    valueRange = 0.30f..0.90f,
                    onValueChange = {
                        onConfigChange(
                            config.copy(
                                activePreset = MirageTaskPreset.CUSTOM,
                                nmsIou = it
                            )
                        )
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Class-Agnostic NMS (agnostic_nms)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = config.agnosticNms,
                        onCheckedChange = {
                            onConfigChange(
                                config.copy(
                                    activePreset = MirageTaskPreset.CUSTOM,
                                    agnosticNms = it
                                )
                            )
                        }
                    )
                }
            }

            Text("CPU Worker Threads (cactus_set_threads)", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Auto", 1 to "1", 2 to "2", 4 to "4").forEach { (count, label) ->
                    FilterChip(
                        selected = config.cpuThreads == count,
                        onClick = { onConfigChange(config.copy(cpuThreads = count)) },
                        label = { Text(label) }
                    )
                }
            }

            HorizontalDivider()

            // 8. Constrained Decision / Structured Form Extraction
            SectionHeader(
                title = "8. Constrained Decision Schema (options.form / extract)",
                subtitle = "Runs Mirage's structured choice / bounded-count decision pass with calibrated probabilities"
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MirageDecisionPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = config.decisionPreset == preset,
                        onClick = {
                            onConfigChange(
                                config.copy(
                                    activePreset = MirageTaskPreset.CUSTOM,
                                    decisionPreset = preset
                                )
                            )
                        },
                        label = { Text(preset.displayLabel) }
                    )
                }
            }

            Text(
                text = config.decisionPreset.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (config.decisionPreset == MirageDecisionPreset.CUSTOM_ENUM) {
                OutlinedTextField(
                    value = config.customDecisionField,
                    onValueChange = {
                        onConfigChange(config.copy(customDecisionField = it))
                    },
                    label = { Text("Decision field key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = config.customDecisionChoices,
                    onValueChange = {
                        onConfigChange(config.copy(customDecisionChoices = it))
                    },
                    label = { Text("Allowed enum choices (comma separated)") },
                    placeholder = { Text("mug, laptop, phone, notebook") },
                    singleLine = false,
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            HorizontalDivider()

            // 9. Live Native C ABI Call Inspector
            SectionHeader(
                title = "Active cactus_describe(...) Payload",
                subtitle = "Exact JSON options & parameters dispatched to the 21.6 MB native runtime"
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "rate=\"${config.samplingDetailLabel}\"  top_n_confidence=${config.topNConfidenceLimit}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "language=\"${config.language.code}\"  keywords=${config.normalizedKeywords()?.replace("\n", " | ")?.let { "\"$it\"" } ?: "null"}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "describe options: ${config.toDescribeOptionsJson()}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                config.toFormOptionsJson()?.let { formPayload ->
                    Text(
                        text = "form pass: $formPayload",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}
