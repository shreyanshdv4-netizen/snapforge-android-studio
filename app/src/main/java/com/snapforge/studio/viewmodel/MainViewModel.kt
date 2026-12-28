package com.snapforge.studio.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.snapforge.studio.data.ApiSettingsState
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PdfUiState(
    val selectedImages: List<SelectedImageItem> = emptyList(),
    val config: PdfConfig = PdfConfig(),
    val isGenerating: Boolean = false,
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

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SecureSettingsRepository(application)
    private val creationsRepository = CreationsRepository(application)
    private val pdfConverterService = PdfConverterService(application)
    private val imageGenerationRepository = ImageGenerationRepository()

    val settingsState: StateFlow<ApiSettingsState> = settingsRepository.settingsFlow
    val creationsState: StateFlow<List<CreationRecord>> = creationsRepository.creationsFlow

    private val _pdfUiState = MutableStateFlow(PdfUiState())
    val pdfUiState: StateFlow<PdfUiState> = _pdfUiState.asStateFlow()

    private val _generatorUiState = MutableStateFlow(PromptGeneratorUiState())
    val generatorUiState: StateFlow<PromptGeneratorUiState> = _generatorUiState.asStateFlow()

    private val _snackbarFlow = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarFlow: SharedFlow<String> = _snackbarFlow.asSharedFlow()

    private var pendingCameraUri: Uri? = null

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
        _pdfUiState.update { current ->
            val newItems = uris.mapIndexed { idx, uri ->
                SelectedImageItem(
                    uri = uri,
                    rotationDegrees = 0,
                    label = "$sourceLabel #${current.selectedImages.size + idx + 1}"
                )
            }
            current.copy(
                selectedImages = current.selectedImages + newItems,
                errorMessage = null
            )
        }
        _snackbarFlow.tryEmit("Added ${uris.size} image${if (uris.size == 1) "" else "s"} to PDF workspace")
    }

    fun addCreationRecordToPdf(record: CreationRecord) {
        val uri = creationsRepository.getShareableFileProviderUri(record)
        _pdfUiState.update { current ->
            val item = SelectedImageItem(
                uri = uri,
                rotationDegrees = 0,
                label = record.title
            )
            current.copy(
                selectedImages = current.selectedImages + item,
                errorMessage = null
            )
        }
        _snackbarFlow.tryEmit("Added \"${record.title}\" to PDF Converter")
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
}
