package com.example.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.formatUserFirestoreMessage
import com.example.data.AiExtractionResult
import com.example.data.RecipeAiExtractor
import com.example.data.RecipeRepository
import com.example.data.SocialVideoExtractor
import com.example.model.Category
import com.example.model.CategoryDisplayItem
import com.example.model.DEFAULT_CATEGORIES
import com.example.model.Recipe
import com.example.model.RecipeDraft
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "MainViewModel"
private const val STOP_TIMEOUT_MS = 5_000L

sealed interface DataUiState<out T> {
    data object Loading : DataUiState<Nothing>
    data class Success<T>(val data: T) : DataUiState<T>
    data class Error(val message: String) : DataUiState<Nothing>
}

sealed interface ImportState {
    data object Idle : ImportState
    data class Processing(
        val stepIndex: Int, // 0: detecting, 1: downloading/reading, 2: AI extracting, 3: done
        val stepLabel: String,
        val detail: String,
    ) : ImportState

    data class Preview(
        val draft: RecipeDraft,
        val analysisMode: String,
        val previewBitmap: Bitmap? = null,
        val warningMessage: String? = null,
    ) : ImportState

    data class Error(
        val message: String,
        val suggestionText: String? = null,
    ) : ImportState
}

data class PendingSharePayload(
    val text: String? = null,
    val videoUri: Uri? = null,
)

class MainViewModel(
    private val repository: RecipeRepository,
    private val videoExtractor: SocialVideoExtractor,
    private val aiExtractor: RecipeAiExtractor,
    val currentUserId: String,
) : ViewModel() {

    val recipesState: StateFlow<DataUiState<List<Recipe>>> = repository.observeRecipes(currentUserId)
        .map<List<Recipe>, DataUiState<List<Recipe>>> { DataUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing recipes", rootError)
            emit(DataUiState.Error(formatUserFirestoreMessage(rootError)))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = DataUiState.Loading
        )

    val customCategoriesState: StateFlow<List<Category>> = repository.observeCategories(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing categories", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = emptyList()
        )

    val categoryDisplayItems: StateFlow<List<CategoryDisplayItem>> = combine(
        recipesState,
        customCategoriesState
    ) { recState, customCats ->
        val recipes = (recState as? DataUiState.Success)?.data.orEmpty()
        val countByName = recipes.groupingBy { it.category.trim().lowercase() }.eachCount()

        val defaults = DEFAULT_CATEGORIES.map { spec ->
            CategoryDisplayItem(
                name = spec.name,
                iconKey = spec.iconKey,
                subtitle = spec.subtitle,
                count = countByName[spec.name.lowercase()] ?: 0,
                isCustom = false
            )
        }
        val defaultNames = defaults.map { it.name.lowercase() }.toSet()
        val customs = customCats
            .filter { it.name.lowercase() !in defaultNames }
            .map { cat ->
                CategoryDisplayItem(
                    name = cat.name,
                    iconKey = cat.iconKey,
                    subtitle = "Categoría personalizada",
                    count = countByName[cat.name.lowercase()] ?: 0,
                    isCustom = true,
                    customDocId = cat.id
                )
            }
        defaults + customs
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = DEFAULT_CATEGORIES.map {
            CategoryDisplayItem(it.name, it.iconKey, it.subtitle, 0, isCustom = false)
        }
    )

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun resetImportState() {
        _importState.value = ImportState.Idle
    }

    fun extractFirstUrl(text: String): String =
        videoExtractor.extractFirstUrl(text) ?: text.trim()

    fun startExtractionFromUrl(urlInput: String, extraCaption: String) {
        val cleanInput = urlInput.trim()
        if (cleanInput.isEmpty() && extraCaption.isBlank()) {
            _importState.value = ImportState.Error(
                message = "Pega un enlace de TikTok, Instagram o Facebook, o describe la receta."
            )
            return
        }

        viewModelScope.launch {
            _importState.value = ImportState.Processing(
                stepIndex = 0,
                stepLabel = "Detectando plataforma…",
                detail = "Preparando enlace compartido"
            )
            try {
                val bundle = if (cleanInput.isNotEmpty() &&
                    (cleanInput.contains("http://", true) || cleanInput.contains("https://", true) ||
                        cleanInput.contains("tiktok", true) || cleanInput.contains("instagram", true) ||
                        cleanInput.contains("facebook", true) || cleanInput.contains("fb.watch", true))
                ) {
                    val normalizedUrl = videoExtractor.extractFirstUrl(cleanInput)
                        ?: if (cleanInput.startsWith("http", true)) cleanInput else "https://$cleanInput"
                    videoExtractor.prepareFromUrl(
                        rawInput = normalizedUrl,
                        extraCaption = extraCaption,
                        onStatus = { status ->
                            _importState.value = ImportState.Processing(
                                stepIndex = 1,
                                stepLabel = "Descargando video y metadatos…",
                                detail = status
                            )
                        }
                    )
                } else {
                    com.example.data.ExtractedMediaBundle(
                        sourcePlatform = com.example.model.SourcePlatform.MANUAL,
                        captionText = listOf(cleanInput, extraCaption).filter { it.isNotBlank() }.joinToString("\n"),
                        analysisMode = "Texto de receta"
                    )
                }

                if (bundle.videoBytes == null &&
                    bundle.keyframes.isEmpty() &&
                    bundle.previewBitmap == null &&
                    bundle.captionText.isBlank() &&
                    bundle.structuredHints.isBlank()
                ) {
                    _importState.value = ImportState.Error(
                        message = bundle.warningMessage
                            ?: "No pudimos leer el video desde ese enlace.",
                        suggestionText = "Tip: Copia la descripción del video o descárgalo y elígelo con «Elegir video de galería»."
                    )
                    return@launch
                }

                _importState.value = ImportState.Processing(
                    stepIndex = 2,
                    stepLabel = "Extrayendo receta con IA…",
                    detail = when {
                        bundle.videoBytes != null -> "Analizando audio hablado y texto en pantalla"
                        bundle.keyframes.isNotEmpty() -> "Analizando fotogramas clave del video"
                        else -> "Organizando ingredientes y pasos en español"
                    }
                )

                val availableCategories = categoryDisplayItems.value.map { it.name }
                when (val result = aiExtractor.extractRecipe(bundle, availableCategories)) {
                    is AiExtractionResult.Success -> {
                        _importState.value = ImportState.Preview(
                            draft = result.draft,
                            analysisMode = bundle.analysisMode,
                            previewBitmap = bundle.previewBitmap,
                            warningMessage = bundle.warningMessage
                        )
                    }
                    is AiExtractionResult.Failure -> {
                        _importState.value = ImportState.Error(
                            message = result.message,
                            suggestionText = bundle.warningMessage
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "URL extraction pipeline failed", e)
                _importState.value = ImportState.Error(
                    message = e.localizedMessage ?: "Ocurrió un error al procesar el enlace."
                )
            }
        }
    }

    fun startExtractionFromLocalVideo(
        videoUri: Uri,
        extraCaption: String,
        sourceUrlHint: String = ""
    ) {
        viewModelScope.launch {
            _importState.value = ImportState.Processing(
                stepIndex = 1,
                stepLabel = "Leyendo archivo de video…",
                detail = "Preparando audio e imagen para analizar"
            )
            try {
                val bundle = videoExtractor.prepareFromLocalVideo(
                    uri = videoUri,
                    extraCaption = extraCaption,
                    sourceUrlHint = sourceUrlHint,
                    onStatus = { status ->
                        _importState.value = ImportState.Processing(
                            stepIndex = 1,
                            stepLabel = "Procesando video…",
                            detail = status
                        )
                    }
                )

                _importState.value = ImportState.Processing(
                    stepIndex = 2,
                    stepLabel = "Extrayendo receta con IA…",
                    detail = if (bundle.videoBytes != null) {
                        "Escuchando el audio y leyendo los ingredientes en video"
                    } else {
                        "Analizando fotogramas clave seleccionados"
                    }
                )

                val availableCategories = categoryDisplayItems.value.map { it.name }
                when (val result = aiExtractor.extractRecipe(bundle, availableCategories)) {
                    is AiExtractionResult.Success -> {
                        _importState.value = ImportState.Preview(
                            draft = result.draft,
                            analysisMode = bundle.analysisMode,
                            previewBitmap = bundle.previewBitmap,
                            warningMessage = bundle.warningMessage
                        )
                    }
                    is AiExtractionResult.Failure -> {
                        _importState.value = ImportState.Error(
                            message = result.message,
                            suggestionText = bundle.warningMessage
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Local video extraction failed", e)
                _importState.value = ImportState.Error(
                    message = e.localizedMessage ?: "No se pudo analizar el video seleccionado."
                )
            }
        }
    }

    fun saveRecipe(draft: RecipeDraft, onSaved: (String) -> Unit = {}) {
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.saveRecipe(currentUserId, draft)
            _isSaving.value = false
            result.fold(
                onSuccess = { id ->
                    _snackbarMessage.value = if (draft.id == null) {
                        "Receta guardada en ${draft.category}"
                    } else {
                        "Receta actualizada"
                    }
                    onSaved(id)
                },
                onFailure = { error ->
                    _snackbarMessage.value = formatUserFirestoreMessage(error)
                }
            )
        }
    }

    fun toggleFavorite(recipe: Recipe) {
        viewModelScope.launch {
            val result = repository.toggleFavorite(currentUserId, recipe.id, !recipe.favorite)
            result.onFailure { error ->
                _snackbarMessage.value = formatUserFirestoreMessage(error)
            }
        }
    }

    fun deleteRecipe(recipeId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            val result = repository.deleteRecipe(currentUserId, recipeId)
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = "Receta eliminada"
                    onDeleted()
                },
                onFailure = { error ->
                    _snackbarMessage.value = formatUserFirestoreMessage(error)
                }
            )
        }
    }

    fun addCategory(name: String, iconKey: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val result = repository.addCategory(currentUserId, name, iconKey)
            result.fold(
                onSuccess = {
                    _snackbarMessage.value = "Categoría «${name.trim()}» creada"
                    onDone()
                },
                onFailure = { error ->
                    _snackbarMessage.value = formatUserFirestoreMessage(error)
                }
            )
        }
    }

    fun deleteCategory(categoryId: String, name: String) {
        viewModelScope.launch {
            val result = repository.deleteCategory(currentUserId, categoryId)
            result.fold(
                onSuccess = { _snackbarMessage.value = "Categoría «$name» eliminada" },
                onFailure = { error -> _snackbarMessage.value = formatUserFirestoreMessage(error) }
            )
        }
    }
}
