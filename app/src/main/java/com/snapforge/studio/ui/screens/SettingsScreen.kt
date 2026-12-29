package com.snapforge.studio.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.snapforge.studio.BuildConfig
import com.snapforge.studio.data.ApiSettingsState
import com.snapforge.studio.data.ThemeMode
import com.snapforge.studio.model.AiProvider
import com.snapforge.studio.viewmodel.MainViewModel
import com.snapforge.studio.viewmodel.UpdateUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settingsState: ApiSettingsState,
    updateState: UpdateUiState,
    viewModel: MainViewModel
) {
    var selectedProvider by remember(settingsState.selectedProvider) {
        mutableStateOf(settingsState.selectedProvider)
    }
    var geminiKey by remember(settingsState.geminiApiKey) {
        mutableStateOf(settingsState.geminiApiKey)
    }
    var geminiModel by remember(settingsState.geminiModel) {
        mutableStateOf(settingsState.geminiModel)
    }
    var hfKey by remember(settingsState.huggingFaceApiKey) {
        mutableStateOf(settingsState.huggingFaceApiKey)
    }
    var hfModel by remember(settingsState.huggingFaceModel) {
        mutableStateOf(settingsState.huggingFaceModel)
    }

    var showGeminiKey by remember { mutableStateOf(false) }
    var showHfKey by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Security Assurance Banner
        ElevatedCard(
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Column {
                    Text(
                        text = "Encrypted Local Key Vault",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "API keys are encrypted on-device via Android Keystore (AES256-GCM) using EncryptedSharedPreferences and are never hardcoded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                    )
                }
            }
        }

        // AI Provider Selection
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Image Generation Backend",
                    style = MaterialTheme.typography.titleMedium
                )

                AiProvider.entries.forEach { provider ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedProvider = provider }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedProvider == provider,
                            onClick = { selectedProvider = provider }
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(
                                text = provider.displayName,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = provider.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Optional API Keys Input Card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = "Custom API Keys (Optional)",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                // Gemini API Key
                OutlinedTextField(
                    value = geminiKey,
                    onValueChange = { geminiKey = it },
                    label = { Text("Google Gemini / Imagen API Key") },
                    placeholder = { Text("Paste AIza... key here") },
                    singleLine = true,
                    visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showGeminiKey = !showGeminiKey }) {
                            Icon(
                                imageVector = if (showGeminiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle key visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = geminiModel,
                    onValueChange = { geminiModel = it },
                    label = { Text("Gemini Image Model ID") },
                    placeholder = { Text(ApiSettingsState.DEFAULT_GEMINI_MODEL) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Hugging Face Token
                OutlinedTextField(
                    value = hfKey,
                    onValueChange = { hfKey = it },
                    label = { Text("Hugging Face Access Token") },
                    placeholder = { Text("Paste hf_... token here") },
                    singleLine = true,
                    visualTransformation = if (showHfKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showHfKey = !showHfKey }) {
                            Icon(
                                imageVector = if (showHfKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle token visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = hfModel,
                    onValueChange = { hfModel = it },
                    label = { Text("Hugging Face Model ID") },
                    placeholder = { Text(ApiSettingsState.DEFAULT_HF_MODEL) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.saveApiSettings(
                                provider = selectedProvider,
                                geminiKey = geminiKey,
                                geminiModel = geminiModel,
                                huggingFaceKey = hfKey,
                                huggingFaceModel = hfModel
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Settings")
                    }

                    OutlinedButton(
                        onClick = {
                            geminiKey = ""
                            hfKey = ""
                            selectedProvider = AiProvider.POLLINATIONS
                            viewModel.clearSavedApiKeys()
                        }
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                }
            }
        }

        // Theme Mode Card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Appearance & Material 3 Theme",
                    style = MaterialTheme.typography.titleMedium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settingsState.darkThemePreference == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = { Text(mode.displayName) }
                        )
                    }
                }
            }
        }

        // Automatic GitHub OTA Updates Card
        ElevatedCard(
            colors = CardDefaults.elevatedCardColors(
                containerColor = if (updateState.availableUpdate != null) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "OTA Software Updates (GitHub Server)",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                Text(
                    text = "Installed: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE}) • 1-Click Self-Installer",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val available = updateState.availableUpdate
                if (available != null) {
                    Text(
                        text = "New version v${available.latestVersionName} available!\n${available.whatsNew}",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else if (!updateState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = updateState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                updateState.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (updateState.isDownloading) {
                    LinearProgressIndicator(
                        progress = { updateState.downloadProgressPercent / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Downloading update... ${updateState.downloadProgressPercent}%",
                        style = MaterialTheme.typography.labelSmall
                    )
                } else if (updateState.isInstalling) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Installing update & restarting automatically...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = { viewModel.checkForUpdates(silent = false) },
                        enabled = !updateState.isChecking && !updateState.isDownloading && !updateState.isInstalling,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (updateState.isChecking) "Checking..." else "Check Updates")
                    }

                    if (available != null) {
                        Button(
                            onClick = { viewModel.startOneClickUpdate() },
                            enabled = !updateState.isDownloading && !updateState.isInstalling,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    updateState.isDownloading -> "${updateState.downloadProgressPercent}%"
                                    updateState.isInstalling -> "Installing..."
                                    else -> "Update Now"
                                }
                            )
                        }
                    }
                }
            }
        }

        // App Compatibility Info Card
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "SnapForge Studio v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Compatibility: Android 11+ (minSdk 30, targetSdk 34 for zero-prompt unattended self-updates) • Scoped Storage compliant.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
