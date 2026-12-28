package com.snapforge.studio.ui.screens

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.snapforge.studio.data.ApiSettingsState
import com.snapforge.studio.model.AspectRatioOption
import com.snapforge.studio.model.CreationRecord
import com.snapforge.studio.model.StylePreset
import com.snapforge.studio.viewmodel.MainViewModel
import com.snapforge.studio.viewmodel.PromptGeneratorUiState
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PromptGeneratorScreen(
    uiState: PromptGeneratorUiState,
    settingsState: ApiSettingsState,
    viewModel: MainViewModel,
    onNavigateToPdfTab: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header Card with active provider indicator
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Prompt to Image Studio",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Engine: ${settingsState.selectedProvider.displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                AssistChip(
                    onClick = onNavigateToSettings,
                    label = { Text("API Keys") },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }

        // Prompt & Controls Card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = uiState.prompt,
                    onValueChange = viewModel::updatePrompt,
                    label = { Text("Describe the image you want to create") },
                    placeholder = {
                        Text("e.g., Futuristic glass botanical observatory floating above snowy mountains at golden hour")
                    },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Style Preset",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StylePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = uiState.selectedStyle == preset,
                            onClick = { viewModel.selectStylePreset(preset) },
                            label = { Text(preset.displayName) }
                        )
                    }
                }

                Text(
                    text = "Aspect Ratio",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AspectRatioOption.entries.forEach { ratio ->
                        FilterChip(
                            selected = uiState.selectedAspectRatio == ratio,
                            onClick = { viewModel.selectAspectRatio(ratio) },
                            label = { Text("${ratio.label} (${ratio.description})") }
                        )
                    }
                }

                Button(
                    onClick = { viewModel.generateAiImage() },
                    enabled = !uiState.isGenerating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (uiState.isGenerating) "Generating Artwork..." else "Generate & Save to Gallery",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }

        // Loading Skeleton Card
        if (uiState.isGenerating) {
            GeneratingSkeletonCard(aspectRatio = uiState.selectedAspectRatio)
        }

        // Error Card with Retry Action
        uiState.errorMessage?.let { err ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { viewModel.generateAiImage() }) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry")
                        }
                        OutlinedButton(onClick = onNavigateToSettings) {
                            Text("Check Settings")
                        }
                    }
                }
            }
        }

        // Generated Image Result Card + 1-Tap "Add to PDF"
        uiState.latestGeneratedRecord?.let { record ->
            GeneratedImageCard(
                record = record,
                onAddToPdf = {
                    viewModel.addCreationRecordToPdf(record)
                    onNavigateToPdfTab()
                },
                onOpen = {
                    try {
                        context.startActivity(viewModel.buildOpenIntent(record))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "No image viewer available.", Toast.LENGTH_SHORT).show()
                    }
                },
                onShare = {
                    context.startActivity(viewModel.buildShareIntent(record))
                }
            )
        }

        // Additional generated images from this session
        val olderSessionImages = uiState.recentGeneratedImages.drop(1)
        if (olderSessionImages.isNotEmpty()) {
            Text(
                text = "Earlier in This Session",
                style = MaterialTheme.typography.titleMedium
            )
            olderSessionImages.forEach { item ->
                GeneratedImageCard(
                    record = item,
                    onAddToPdf = {
                        viewModel.addCreationRecordToPdf(item)
                        onNavigateToPdfTab()
                    },
                    onOpen = {
                        runCatching { context.startActivity(viewModel.buildOpenIntent(item)) }
                    },
                    onShare = {
                        context.startActivity(viewModel.buildShareIntent(item))
                    }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun GeneratingSkeletonCard(aspectRatio: AspectRatioOption) {
    val transition = rememberInfiniteTransition(label = "skeleton_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio.ratioFloat.coerceIn(0.65f, 1.8f))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator()
                Text(
                    text = "Rendering AI artwork (${aspectRatio.label})...",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun GeneratedImageCard(
    record: CreationRecord,
    onAddToPdf: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val imageModel: Any = record.localCachePath?.let { File(it) } ?: record.mediaStoreUri

            AsyncImage(
                model = imageModel,
                contentDescription = record.title,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = record.title,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${record.subtitle} • Saved to Gallery",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 1-Tap Unified Workflow: Add directly to Image-to-PDF Converter
            Button(
                onClick = onAddToPdf,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add to PDF")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpen,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open")
                }
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }
            }
        }
    }
}
