package com.example.data

import android.util.Log
import com.example.model.DEFAULT_CATEGORIES
import com.example.model.DifficultyLevel
import com.example.model.RecipeDraft
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "RecipeAiExtractor"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

sealed interface AiExtractionResult {
    data class Success(val draft: RecipeDraft) : AiExtractionResult
    data class Failure(val message: String) : AiExtractionResult
}

class RecipeAiExtractor {

    private val recipeSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Nombre claro y apetitoso de la receta en español"),
            "summary" to Schema.string(description = "Resumen corto de 1 frase en español (máximo 200 caracteres)"),
            "category" to Schema.string(description = "Categoría que mejor encaja en español"),
            "prepTimeMinutes" to Schema.integer(description = "Tiempo estimado de preparación en minutos"),
            "cookTimeMinutes" to Schema.integer(description = "Tiempo estimado de cocción en minutos"),
            "servings" to Schema.integer(description = "Número estimado de porciones"),
            "difficulty" to Schema.enumeration(
                values = listOf("Fácil", "Media", "Difícil"),
                description = "Nivel de dificultad de la receta"
            ),
            "ingredients" to Schema.array(
                items = Schema.string(),
                description = "Lista de ingredientes con cantidades exactas en español, uno por elemento"
            ),
            "steps" to Schema.array(
                items = Schema.string(),
                description = "Instrucciones paso a paso claras y numerables en español"
            ),
            "tips" to Schema.string(description = "Consejo útil del chef o sugerencia para servir en español"),
            "authorHandle" to Schema.string(description = "Usuario o creador detectado si aparece")
        ),
        optionalProperties = listOf("tips", "authorHandle")
    )

    private val sharedSystemInstruction = content {
        text(
            "Eres un chef y editor culinario experto que convierte videos de cocina de TikTok, " +
                "Instagram y Facebook en recetas estructuradas en español neutro. " +
                "Si recibes video/audio, escucha cuidadosamente la voz en off y lee cualquier texto " +
                "en pantalla. Si recibes imágenes o fotogramas, identifica los ingredientes y pasos visibles. " +
                "Nunca inventes información no relacionada; si alguna cantidad exacta no se menciona, " +
                "indica 'al gusto' o una estimación razonable y acláralo brevemente en el consejo. " +
                "Redacta siempre ingredientes con cantidades primero (ej: '2 tazas de harina de trigo'). " +
                "Devuelve exclusivamente el JSON conforme al esquema solicitado."
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = recipeSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW minimizes latency safely.
    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun extractRecipe(
        bundle: ExtractedMediaBundle,
        availableCategories: List<String>
    ): AiExtractionResult {
        val hasMedia = bundle.videoBytes != null ||
            bundle.keyframes.isNotEmpty() ||
            bundle.previewBitmap != null
        val hasText = bundle.captionText.isNotBlank() || bundle.structuredHints.isNotBlank()
        if (!hasMedia && !hasText) {
            return AiExtractionResult.Failure(
                "No se encontraron datos suficientes del video. Pega la descripción o elige el video desde tu galería."
            )
        }

        val categoryOptions = availableCategories.ifEmpty {
            DEFAULT_CATEGORIES.map { it.name }
        }.joinToString(", ")

        val prompt = content {
            text(
                buildString {
                    appendLine("Extrae la receta completa en español a partir del contenido adjunto.")
                    appendLine("Plataforma de origen: ${bundle.sourcePlatform.label}")
                    if (bundle.authorHandle.isNotBlank()) {
                        appendLine("Creador detectado: ${bundle.authorHandle}")
                    }
                    if (bundle.sourceUrl.isNotBlank()) {
                        appendLine("Enlace de referencia: ${bundle.sourceUrl}")
                    }
                    appendLine("Elige una categoría de esta lista si encaja: $categoryOptions")
                    if (bundle.captionText.isNotBlank()) {
                        appendLine("\nDescripción / texto / transcripción:")
                        appendLine(bundle.captionText.take(6000))
                    }
                    if (bundle.structuredHints.isNotBlank()) {
                        appendLine("\nMetadatos estructurados encontrados en la página:")
                        appendLine(bundle.structuredHints.take(4000))
                    }
                }
            )
            val videoBytes = bundle.videoBytes
            if (videoBytes != null && videoBytes.isNotEmpty()) {
                inlineData(videoBytes, bundle.videoMimeType)
                text("Analiza tanto el audio hablado como el texto en pantalla y los pasos visuales de este video.")
            } else if (bundle.keyframes.isNotEmpty()) {
                bundle.keyframes.forEachIndexed { idx, frame ->
                    text("Fotograma ${idx + 1} del video:")
                    image(frame)
                }
            } else if (bundle.previewBitmap != null) {
                text("Imagen de portada del video:")
                image(bundle.previewBitmap)
            }
        }

        return try {
            val jsonString = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                return AiExtractionResult.Failure("La IA devolvió una respuesta vacía. Intenta de nuevo.")
            }

            val json = JSONObject(jsonString)
            val ingredientsJson = json.optJSONArray("ingredients")
            val ingredients = buildList {
                if (ingredientsJson != null) {
                    for (i in 0 until ingredientsJson.length()) {
                        val item = ingredientsJson.optString(i).trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }
            val stepsJson = json.optJSONArray("steps")
            val steps = buildList {
                if (stepsJson != null) {
                    for (i in 0 until stepsJson.length()) {
                        val item = stepsJson.optString(i).trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }

            val draft = RecipeDraft(
                title = json.optString("title", "Receta importada").trim().ifEmpty { "Receta importada" }.take(120),
                summary = json.optString("summary", "").trim().take(400),
                sourcePlatform = bundle.sourcePlatform,
                sourceUrl = bundle.sourceUrl.take(1000),
                category = json.optString("category", "Comidas").trim().ifEmpty { "Comidas" }.take(60),
                prepTimeMinutes = json.optInt("prepTimeMinutes", 15).coerceIn(0, 1440),
                cookTimeMinutes = json.optInt("cookTimeMinutes", 20).coerceIn(0, 1440),
                servings = json.optInt("servings", 4).coerceIn(1, 100),
                difficulty = DifficultyLevel.normalize(json.optString("difficulty", "Media")),
                ingredients = ingredients,
                steps = steps,
                tips = json.optString("tips", "").trim().take(1000),
                authorHandle = json.optString("authorHandle", bundle.authorHandle).trim()
                    .ifEmpty { bundle.authorHandle }.take(100),
                thumbnailUrl = bundle.thumbnailUrl.take(1500),
                favorite = false
            )
            AiExtractionResult.Success(draft)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI extraction timed out after fallback", e)
            AiExtractionResult.Failure("La extracción tardó demasiado. Intenta con un video más corto o añade la descripción.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI recipe extraction failed", e)
            AiExtractionResult.Failure(
                e.localizedMessage ?: "No se pudo extraer la receta con IA. Intenta de nuevo."
            )
        }
    }
}
