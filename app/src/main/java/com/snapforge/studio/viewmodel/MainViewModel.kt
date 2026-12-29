package com.snapforge.studio.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.snapforge.studio.data.ApiSettingsState
import com.snapforge.studio.data.AutoCropProcessor
import com.snapforge.studio.data.CreationsRepository
import com.snapforge.studio.data.ImageGenerationRepository
import com.snapforge.studio.data.PdfConverterService
import com.snapforge.studio.data.SecureSettingsRepository
import com.snapforge.studio.data.ThemeMode
import com.snapforge.studio.model.AiProvider
import com.snapforge.studio.model.AspectRatioOption
import com.snapforge.studio.model.CreationRecord
import com.snapforge.studio.model.PdfConfig
import com.snapforge.studio.model.PdfMargin
import com.snapforge.studio.model.PdfPageSize
import com.snapforge.studio.model.PdfQuality
import com.snapforge.studio.model.SelectedImageItem
import com.snapforge.studio.model.StylePreset
import com.snapforge.studio.update.AppUpdateInfo
import com.snapforge.studio.update.AppUpdateManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class PdfUiState(
    val selectedImages: List<SelectedImageItem> = emptyList(),
    val config: PdfConfig = PdfConfig(),
    val isGenerating: Boolean = false,
    val isAutoCropping: Boolean = false,
    val currentPageProgress: Int = 0,
    val totalPagesProgress: Int = 0,
    val lastCreatedPdf: CreationRecord? = null,
    val errorMessage: String? = null
)

data class PromptGeneratorUiState(
    val prompt: String = "",
    val selectedStyle: StylePreset = StylePreset.PHOTOREALISTIC,
    val selectedAspectRatio: AspectRatioOption = AspectRatioOption.SQUARE,
    val isGenerating: Boolean = false,
    val latestGeneratedRecord: CreationRecord? = null,
    val errorMessage: String? = null,
    val recentGeneratedImages: List<CreationRecord> = emptyList()
)

data class UpdateUiState(
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val showUpdateDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val isInstalling: Boolean = false,
    val downloadProgressPercent: Int = 0,
    val awaitingInstallPermission: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SecureSettingsRepository(application)
    private val creationsRepository = CreationsRepository(application)
    private val pdfConverterService = PdfConverterService(application)
    private val autoCropProcessor = AutoCropProcessor(application)
    private val imageGenerationRepository = ImageGenerationRepository()
    private val appUpdateManager = AppUpdateManager(application)

    val settingsState: StateFlow<ApiSettingsState> = settingsRepository.settingsFlow
    val creationsState: StateFlow<List<CreationRecord>> = creationsRepository.creationsFlow

    private val _pdfUiState = MutableStateFlow(PdfUiState())
    val pdfUiState: StateFlow<PdfUiState> = _pdfUiState.asStateFlow()

    private val _generatorUiState = MutableStateFlow(PromptGeneratorUiState())
    val generatorUiState: StateFlow<PromptGeneratorUiState> = _generatorUiState.asStateFlow()

    private val _updateUiState = MutableStateFlow(UpdateUiState())
    val updateUiState: StateFlow<UpdateUiState> = _updateUiState.asStateFlow()

    private val _snackbarFlow = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarFlow: SharedFlow<String> = _snackbarFlow.asSharedFlow()

    private var pendingCameraUri: Uri? = null
    private var downloadedUpdateApk: File? = null
    private var downloadedUpdateVersion: String? = null

    init {
        checkForUpdates(silent = true)
    }

    // --- Camera & Image Picker Actions ---

    fun prepareCameraCaptureUri(): Uri {
        val uri = creationsRepository.createTempCameraImageUri()
        pendingCameraUri = uri
        return uri
    }

    fun onCameraCaptureResult(success: Boolean) {
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            addImagesToPdf(listOf(uri), sourceLabel = "Camera")
        }
    }

    fun addImagesToPdf(uris: List<Uri>, sourceLabel: String = "Gallery") {
        if (uris.isEmpty()) return
        val newItems = uris.mapIndexed { idx, uri ->
            SelectedImageItem(
                uri = uri,
                originalUri = uri,
                rotationDegrees = 0,
                isAutoCropped = false,
                label = "$sourceLabel #${_pdfUiState.value.selectedImages.size + idx + 1}"
            )
        }
        _pdfUiState.update { current ->
            current.copy(
                selectedImages = current.selectedImages + newItems,
                errorMessage = null
            )
        }
        _snackbarFlow.tryEmit("Added ${uris.size} image${if (uris.size == 1) "" else "s"} to PDF workspace")

        if (_pdfUiState.value.config.autoCropOnImport) {
            autoCropSpecificItems(newItems.map { it.id }, silentWhenNoBorder = true)
        }
    }

    fun addCreationRecordToPdf(record: CreationRecord) {
        val uri = creationsRepository.getShareableFileProviderUri(record)
        val item = SelectedImageItem(
            uri = uri,
            originalUri = uri,
            rotationDegrees = 0,
            isAutoCropped = false,
            label = record.title
        )
        _pdfUiState.update { current ->
            current.copy(
                selectedImages = current.selectedImages + item,
                errorMessage = null
            )
        }
        _snackbarFlow.tryEmit("Added \"${record.title}\" to PDF Converter")

        if (_pdfUiState.value.config.autoCropOnImport) {
            autoCropSpecificItems(listOf(item.id), silentWhenNoBorder = true)
        }
    }

    fun toggleAutoCropPdfImage(id: String) {
        val target = _pdfUiState.value.selectedImages.find { it.id == id } ?: return
        if (_pdfUiState.value.isAutoCropping) return

        // If already auto-cropped, restore original uncropped image in 1 tap
        if (target.isAutoCropped) {
            _pdfUiState.update { current ->
                current.copy(
                    selectedImages = current.selectedImages.map { item ->
                        if (item.id == id) {
                            item.copy(uri = item.originalUri, isAutoCropped = false)
                        } else {
                            item
                        }
                    }
                )
            }
            _snackbarFlow.tryEmit("Restored original uncropped image")
            return
        }

        autoCropSpecificItems(listOf(id), silentWhenNoBorder = false)
    }

    fun autoCropAllPdfImages() {
        val uncroppedIds = _pdfUiState.value.selectedImages
            .filterNot { it.isAutoCropped }
            .map { it.id }

        if (uncroppedIds.isEmpty()) {
            // If all images are already auto-cropped, allow restoring all originals
            if (_pdfUiState.value.selectedImages.isNotEmpty()) {
                _pdfUiState.update { current ->
                    current.copy(
                        selectedImages = current.selectedImages.map { item ->
                            item.copy(uri = item.originalUri, isAutoCropped = false)
                        }
                    )
                }
                _snackbarFlow.tryEmit("Restored all pages to original bounds")
            }
            return
        }

        autoCropSpecificItems(uncroppedIds, silentWhenNoBorder = false)
    }

    private fun autoCropSpecificItems(targetIds: List<String>, silentWhenNoBorder: Boolean) {
        if (targetIds.isEmpty()) return
        viewModelScope.launch {
            _pdfUiState.update { it.copy(isAutoCropping = true, errorMessage = null) }

            var croppedCount = 0
            for (id in targetIds) {
                val item = _pdfUiState.value.selectedImages.find { it.id == id } ?: continue
                val result = autoCropProcessor.autoCropImage(item.originalUri)
                result.onSuccess { outcome ->
                    if (outcome.wasCropped) {
                        croppedCount++
                        _pdfUiState.update { current ->
                            current.copy(
                                selectedImages = current.selectedImages.map { existing ->
                                    if (existing.id == id) {
                                        existing.copy(
                                            uri = outcome.croppedUri,
                                            isAutoCropped = true
                                        )
                                    } else {
                                        existing
                                    }
                                }
                            )
                        }
                    }
                }
            }

            _pdfUiState.update { it.copy(isAutoCropping = false) }

            if (croppedCount > 0) {
                _snackbarFlow.emit(
                    "Auto-cropped $croppedCount page${if (croppedCount == 1) "" else "s"}"
                )
            } else if (!silentWhenNoBorder) {
                _snackbarFlow.emit("No outer borders detected — image already fills the frame")
            }
        }
    }

    fun updateAutoCropOnImport(enabled: Boolean) {
        _pdfUiState.update { it.copy(config = it.config.copy(autoCropOnImport = enabled)) }
        if (enabled && _pdfUiState.value.selectedImages.any { !it.isAutoCropped }) {
            autoCropAllPdfImages()
        }
    }

    fun rotatePdfImage(id: String) {
        _pdfUiState.update { current ->
            current.copy(
                selectedImages = current.selectedImages.map { item ->
                    if (item.id == id) {
                        item.copy(rotationDegrees = (item.rotationDegrees + 90) % 360)
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun movePdfImage(index: Int, delta: Int) {
        _pdfUiState.update { current ->
            val list = current.selectedImages.toMutableList()
            val target = index + delta
            if (index in list.indices && target in list.indices) {
                val moved = list.removeAt(index)
                list.add(target, moved)
            }
            current.copy(selectedImages = list)
        }
    }

    fun removePdfImage(id: String) {
        _pdfUiState.update { current ->
            current.copy(
                selectedImages = current.selectedImages.filterNot { it.id == id }
            )
        }
    }

    fun clearPdfWorkspace() {
        _pdfUiState.update { current ->
            current.copy(
                selectedImages = emptyList(),
                lastCreatedPdf = null,
                errorMessage = null
            )
        }
    }

    fun updatePdfFileName(name: String) {
        _pdfUiState.update { it.copy(config = it.config.copy(fileName = name)) }
    }

    fun updatePdfPageSize(pageSize: PdfPageSize) {
        _pdfUiState.update { it.copy(config = it.config.copy(pageSize = pageSize)) }
    }

    fun updatePdfMargin(margin: PdfMargin) {
        _pdfUiState.update { it.copy(config = it.config.copy(margin = margin)) }
    }

    fun updatePdfQuality(quality: PdfQuality) {
        _pdfUiState.update { it.copy(config = it.config.copy(quality = quality)) }
    }

    fun generatePdfDocument() {
        val snapshot = _pdfUiState.value
        if (snapshot.isGenerating) return
        if (snapshot.selectedImages.isEmpty()) {
            _pdfUiState.update { it.copy(errorMessage = "Please select at least one image first.") }
            return
        }

        viewModelScope.launch {
            _pdfUiState.update {
                it.copy(
                    isGenerating = true,
                    currentPageProgress = 0,
                    totalPagesProgress = snapshot.selectedImages.size,
                    errorMessage = null,
                    lastCreatedPdf = null
                )
            }

            val genResult = pdfConverterService.generatePdf(
                images = snapshot.selectedImages,
                config = snapshot.config,
                onProgress = { page, total ->
                    _pdfUiState.update { state ->
                        state.copy(
                            currentPageProgress = page,
                            totalPagesProgress = total
                        )
                    }
                }
            )

            genResult.fold(
                onSuccess = { tempPdf ->
                    val saveResult = creationsRepository.savePdfFileToDownloads(
                        sourcePdfFile = tempPdf,
                        requestedFileName = snapshot.config.fileName,
                        pageCount = snapshot.selectedImages.size,
                        pageSizeLabel = snapshot.config.pageSize.name
                    )
                    tempPdf.delete()

                    saveResult.fold(
                        onSuccess = { record ->
                            _pdfUiState.update {
                                it.copy(
                                    isGenerating = false,
                                    lastCreatedPdf = record,
                                    errorMessage = null
                                )
                            }
                            _snackbarFlow.emit("Saved ${record.title} to Downloads")
                        },
                        onFailure = { err ->
                            _pdfUiState.update {
                                it.copy(
                                    isGenerating = false,
                                    errorMessage = err.message ?: "Failed saving PDF to Downloads."
                                )
                            }
                        }
                    )
                },
                onFailure = { err ->
                    _pdfUiState.update {
                        it.copy(
                            isGenerating = false,
                            errorMessage = err.message ?: "Failed generating PDF document."
                        )
                    }
                }
            )
        }
    }

    // --- Prompt to Image Generator Actions ---

    fun updatePrompt(newPrompt: String) {
        _generatorUiState.update { it.copy(prompt = newPrompt, errorMessage = null) }
    }

    fun selectStylePreset(preset: StylePreset) {
        _generatorUiState.update { it.copy(selectedStyle = preset) }
    }

    fun selectAspectRatio(ratio: AspectRatioOption) {
        _generatorUiState.update { it.copy(selectedAspectRatio = ratio) }
    }

    fun generateAiImage() {
        val current = _generatorUiState.value
        if (current.isGenerating) return
        if (current.prompt.isBlank()) {
            _generatorUiState.update {
                it.copy(errorMessage = "Describe what you want to create in the prompt box.")
            }
            return
        }

        viewModelScope.launch {
            _generatorUiState.update {
                it.copy(
                    isGenerating = true,
                    errorMessage = null
                )
            }

            val result = imageGenerationRepository.generateImage(
                prompt = current.prompt,
                style = current.selectedStyle,
                aspectRatio = current.selectedAspectRatio,
                settings = settingsState.value
            )

            result.fold(
                onSuccess = { payload ->
                    val saveResult = creationsRepository.saveGeneratedBitmapToGallery(
                        bitmap = payload.bitmap,
                        promptSummary = current.prompt,
                        providerLabel = payload.providerUsed.displayName.substringBefore(" (")
                    )
                    payload.bitmap.recycle()

                    saveResult.fold(
                        onSuccess = { record ->
                            _generatorUiState.update { state ->
                                state.copy(
                                    isGenerating = false,
                                    latestGeneratedRecord = record,
                                    recentGeneratedImages = listOf(record) + state.recentGeneratedImages,
                                    errorMessage = null
                                )
                            }
                            _snackbarFlow.emit("Saved generated image to Gallery")
                        },
                        onFailure = { err ->
                            _generatorUiState.update { state ->
                                state.copy(
                                    isGenerating = false,
                                    errorMessage = err.message ?: "Failed saving generated image to Gallery."
                                )
                            }
                        }
                    )
                },
                onFailure = { err ->
                    _generatorUiState.update { state ->
                        state.copy(
                            isGenerating = false,
                            errorMessage = err.message ?: "Image generation failed. Tap Retry."
                        )
                    }
                }
            )
        }
    }

    // --- Creations / History & Intents ---

    fun buildOpenIntent(record: CreationRecord): Intent =
        creationsRepository.buildOpenIntent(record)

    fun buildShareIntent(record: CreationRecord): Intent =
        creationsRepository.buildShareIntent(record)

    fun deleteCreation(record: CreationRecord) {
        viewModelScope.launch {
            creationsRepository.deleteRecord(record)
            _generatorUiState.update { state ->
                state.copy(
                    latestGeneratedRecord = state.latestGeneratedRecord?.takeUnless { it.id == record.id },
                    recentGeneratedImages = state.recentGeneratedImages.filterNot { it.id == record.id }
                )
            }
            _pdfUiState.update { state ->
                state.copy(
                    lastCreatedPdf = state.lastCreatedPdf?.takeUnless { it.id == record.id }
                )
            }
            _snackbarFlow.emit("Deleted ${record.title}")
        }
    }

    // --- Settings Actions ---

    fun saveApiSettings(
        provider: AiProvider,
        geminiKey: String,
        geminiModel: String,
        huggingFaceKey: String,
        huggingFaceModel: String
    ) {
        settingsRepository.saveApiKeys(
            provider = provider,
            geminiKey = geminiKey,
            geminiModel = geminiModel,
            huggingFaceKey = huggingFaceKey,
            huggingFaceModel = huggingFaceModel
        )
        _snackbarFlow.tryEmit("Saved encrypted API settings (${provider.displayName})")
    }

    fun clearSavedApiKeys() {
        settingsRepository.clearAllApiKeys()
        _snackbarFlow.tryEmit("Cleared saved API keys and switched to Pollinations Free endpoint")
    }

    fun setThemeMode(mode: ThemeMode) {
        settingsRepository.updateThemeMode(mode)
    }

    // --- Automatic GitHub OTA Update Actions ---

    fun checkForUpdates(silent: Boolean = false) {
        if (_updateUiState.value.isChecking || _updateUiState.value.isDownloading) return

        viewModelScope.launch {
            _updateUiState.update {
                it.copy(
                    isChecking = true,
                    errorMessage = if (silent) null else it.errorMessage,
                    statusMessage = if (silent) null else "Checking GitHub update server..."
                )
            }

            val result = appUpdateManager.checkForUpdate()
            result.fold(
                onSuccess = { updateInfo ->
                    if (updateInfo != null) {
                        _updateUiState.update {
                            it.copy(
                                isChecking = false,
                                availableUpdate = updateInfo,
                                showUpdateDialog = true,
                                statusMessage = "Update v${updateInfo.latestVersionName} available",
                                errorMessage = null
                            )
                        }
                    } else {
                        _updateUiState.update {
                            it.copy(
                                isChecking = false,
                                availableUpdate = null,
                                showUpdateDialog = false,
                                statusMessage = if (silent) null else "You are on the latest version.",
                                errorMessage = null
                            )
                        }
                        if (!silent) {
                            _snackbarFlow.emit("SnapForge Studio is up to date!")
                        }
                    }
                },
                onFailure = { err ->
                    _updateUiState.update {
                        it.copy(
                            isChecking = false,
                            statusMessage = null,
                            errorMessage = if (silent) null else (err.message ?: "Could not reach GitHub update server.")
                        )
                    }
                }
            )
        }
    }

    fun openUpdateDialog() {
        if (_updateUiState.value.availableUpdate != null) {
            _updateUiState.update { it.copy(showUpdateDialog = true, errorMessage = null) }
        }
    }

    fun dismissUpdateDialog() {
        if (!_updateUiState.value.isDownloading) {
            _updateUiState.update { it.copy(showUpdateDialog = false) }
        }
    }

    fun startOneClickUpdate() {
        val current = _updateUiState.value
        val info = current.availableUpdate ?: return
        if (current.isDownloading) return

        viewModelScope.launch {
            val cachedApk = downloadedUpdateApk
            val apkFile = if (
                cachedApk != null &&
                cachedApk.exists() &&
                downloadedUpdateVersion == info.latestVersionName
            ) {
                cachedApk
            } else {
                _updateUiState.update {
                    it.copy(
                        isDownloading = true,
                        downloadProgressPercent = 0,
                        errorMessage = null,
                        statusMessage = "Downloading v${info.latestVersionName} from GitHub..."
                    )
                }

                val downloadResult = appUpdateManager.downloadUpdateApk(info) { pct ->
                    _updateUiState.update { state ->
                        state.copy(downloadProgressPercent = pct)
                    }
                }

                downloadResult.getOrElse { err ->
                    _updateUiState.update {
                        it.copy(
                            isDownloading = false,
                            errorMessage = err.message ?: "Failed to download update.",
                            statusMessage = null
                        )
                    }
                    return@launch
                }.also { downloaded ->
                    downloadedUpdateApk = downloaded
                    downloadedUpdateVersion = info.latestVersionName
                    _updateUiState.update {
                        it.copy(isDownloading = false, downloadProgressPercent = 100)
                    }
                }
            }

            if (!appUpdateManager.canInstallPackages()) {
                _updateUiState.update {
                    it.copy(
                        awaitingInstallPermission = true,
                        statusMessage = "Enable \"Allow from this source\" once to install automatically.",
                        errorMessage = null
                    )
                }
                runCatching {
                    getApplication<Application>().startActivity(
                        appUpdateManager.buildUnknownSourcesSettingsIntent()
                    )
                }.onFailure { err ->
                    _updateUiState.update {
                        it.copy(
                            awaitingInstallPermission = false,
                            errorMessage = err.message ?: "Unable to open install permission settings."
                        )
                    }
                }
                return@launch
            }

            triggerPackageInstall(apkFile)
        }
    }

    fun onAppResumed() {
        val state = _updateUiState.value
        val apkFile = downloadedUpdateApk
        if (
            state.awaitingInstallPermission &&
            apkFile != null &&
            apkFile.exists() &&
            appUpdateManager.canInstallPackages()
        ) {
            _updateUiState.update {
                it.copy(
                    awaitingInstallPermission = false,
                    statusMessage = "Installing update...",
                    errorMessage = null
                )
            }
            viewModelScope.launch {
                triggerPackageInstall(apkFile)
            }
        }
    }

    private suspend fun triggerPackageInstall(apkFile: File) {
        _updateUiState.update {
            it.copy(
                isInstalling = true,
                statusMessage = "Installing update & restarting SnapForge Studio...",
                errorMessage = null
            )
        }
        val installResult = appUpdateManager.installApk(apkFile)
        installResult.onFailure { err ->
            _updateUiState.update {
                it.copy(
                    isInstalling = false,
                    statusMessage = null,
                    errorMessage = err.message ?: "Failed to start APK installer."
                )
            }
        }
    }
}
