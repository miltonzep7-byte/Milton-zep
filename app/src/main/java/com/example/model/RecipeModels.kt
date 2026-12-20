package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.Locale
import kotlin.math.abs

enum class SourcePlatform(val label: String) {
    TIKTOK("TikTok"),
    INSTAGRAM("Instagram"),
    FACEBOOK("Facebook"),
    VIDEO_LOCAL("Video local"),
    MANUAL("Manual");

    companion object {
        fun fromRaw(raw: String?): SourcePlatform =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MANUAL

        fun detectFromUrl(url: String): SourcePlatform {
            val lower = url.lowercase(Locale.ROOT)
            return when {
                "tiktok.com" in lower || "vm.tiktok" in lower || "vt.tiktok" in lower -> TIKTOK
                "instagram.com" in lower || "instagr.am" in lower -> INSTAGRAM
                "facebook.com" in lower || "fb.watch" in lower || "fb.com" in lower -> FACEBOOK
                else -> MANUAL
            }
        }
    }
}

enum class DifficultyLevel(val label: String) {
    FACIL("Fácil"),
    MEDIA("Media"),
    DIFICIL("Difícil");

    companion object {
        val allLabels: List<String> = entries.map { it.label }

        fun normalize(raw: String?): String = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "fácil", "facil", "easy" -> FACIL.label
            "difícil", "dificil", "hard", "avanzada" -> DIFICIL.label
            else -> MEDIA.label
        }
    }
}

data class DefaultCategorySpec(
    val name: String,
    val iconKey: String,
    val subtitle: String
)

val DEFAULT_CATEGORIES: List<DefaultCategorySpec> = listOf(
    DefaultCategorySpec("Desayunos", "free_breakfast", "Huevos, licuados y más"),
    DefaultCategorySpec("Comidas", "restaurant", "Platos fuertes diarios"),
    DefaultCategorySpec("Cenas", "dinner_dining", "Opciones ricas y ligeras"),
    DefaultCategorySpec("Postres", "bakery_dining", "Pasteles, flanes y dulces"),
    DefaultCategorySpec("Saludable", "eco", "Bowls, ensaladas y fit"),
    DefaultCategorySpec("Rápidas", "bolt", "Listas en menos de 20 min"),
    DefaultCategorySpec("Bebidas", "local_cafe", "Aguas, cafés y cócteles"),
    DefaultCategorySpec("Antojitos", "local_fire_department", "Botanas, salsas y snacks"),
)

val CATEGORY_ICON_OPTIONS: List<Pair<String, String>> = listOf(
    "restaurant" to "Plato",
    "free_breakfast" to "Desayuno",
    "dinner_dining" to "Cena",
    "bakery_dining" to "Postre",
    "eco" to "Verde",
    "bolt" to "Rápida",
    "local_cafe" to "Bebida",
    "local_fire_department" to "Picante",
    "soup_kitchen" to "Sopas",
    "ramen_dining" to "Pastas",
    "bookmark" to "Especial",
)

@Keep
@IgnoreExtraProperties
data class Recipe(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val summary: String = "",
    val sourcePlatform: String = SourcePlatform.MANUAL.name,
    val sourceUrl: String = "",
    val category: String = "Comidas",
    val prepTimeMinutes: Long = 15L,
    val cookTimeMinutes: Long = 20L,
    val servings: Long = 4L,
    val difficulty: String = DifficultyLevel.FACIL.label,
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val tips: String = "",
    val authorHandle: String = "",
    val thumbnailUrl: String = "",
    val favorite: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val platformEnum: SourcePlatform
        get() = SourcePlatform.fromRaw(sourcePlatform)

    val totalTimeMinutes: Long
        get() = (prepTimeMinutes + cookTimeMinutes).coerceAtLeast(0L)
}

@Keep
@IgnoreExtraProperties
data class Category(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val iconKey: String = "bookmark",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

data class RecipeDraft(
    val id: String? = null,
    val title: String = "",
    val summary: String = "",
    val sourcePlatform: SourcePlatform = SourcePlatform.MANUAL,
    val sourceUrl: String = "",
    val category: String = "Comidas",
    val prepTimeMinutes: Int = 15,
    val cookTimeMinutes: Int = 20,
    val servings: Int = 4,
    val difficulty: String = DifficultyLevel.FACIL.label,
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val tips: String = "",
    val authorHandle: String = "",
    val thumbnailUrl: String = "",
    val favorite: Boolean = false,
) {
    companion object {
        fun fromRecipe(recipe: Recipe): RecipeDraft = RecipeDraft(
            id = recipe.id,
            title = recipe.title,
            summary = recipe.summary,
            sourcePlatform = recipe.platformEnum,
            sourceUrl = recipe.sourceUrl,
            category = recipe.category,
            prepTimeMinutes = recipe.prepTimeMinutes.toInt().coerceIn(0, 1440),
            cookTimeMinutes = recipe.cookTimeMinutes.toInt().coerceIn(0, 1440),
            servings = recipe.servings.toInt().coerceIn(1, 100),
            difficulty = DifficultyLevel.normalize(recipe.difficulty),
            ingredients = recipe.ingredients,
            steps = recipe.steps,
            tips = recipe.tips,
            authorHandle = recipe.authorHandle,
            thumbnailUrl = recipe.thumbnailUrl,
            favorite = recipe.favorite,
        )
    }
}

data class CategoryDisplayItem(
    val name: String,
    val iconKey: String,
    val subtitle: String,
    val count: Int,
    val isCustom: Boolean,
    val customDocId: String? = null,
)

/**
 * Scales leading numeric quantities inside Spanish ingredient lines (e.g., "2 tazas de harina",
 * "1/2 cebolla", "1.5 cdas de aceite") when the user adjusts servings in RecipeDetailScreen.
 */
fun scaleIngredientLine(line: String, baseServings: Int, targetServings: Int): String {
    if (baseServings <= 0 || targetServings <= 0 || baseServings == targetServings) return line
    val ratio = targetServings.toDouble() / baseServings.toDouble()
    val leadingRegex = Regex("^\\s*(\\d+\\s+\\d+/\\d+|\\d+/\\d+|\\d+(?:[.,]\\d+)?)(?=\\s|$)")
    val match = leadingRegex.find(line) ?: return line
    val rawNum = match.groupValues[1]
    val value = parseFlexibleNumber(rawNum) ?: return line
    val scaled = value * ratio
    val formatted = formatFriendlyQuantity(scaled)
    return line.replaceRange(match.range, formatted)
}

private fun parseFlexibleNumber(raw: String): Double? {
    val trimmed = raw.trim().replace(',', '.')
    return when {
        trimmed.contains(' ') && trimmed.contains('/') -> {
            val parts = trimmed.split(Regex("\\s+"), limit = 2)
            val whole = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
            val frac = parseFraction(parts.getOrNull(1) ?: return null) ?: return null
            whole + frac
        }
        trimmed.contains('/') -> parseFraction(trimmed)
        else -> trimmed.toDoubleOrNull()
    }
}

private fun parseFraction(raw: String): Double? {
    val pieces = raw.split('/')
    if (pieces.size != 2) return null
    val num = pieces[0].trim().toDoubleOrNull() ?: return null
    val den = pieces[1].trim().toDoubleOrNull() ?: return null
    return if (den == 0.0) null else num / den
}

private fun formatFriendlyQuantity(value: Double): String {
    val rounded = (value * 100).toLong() / 100.0
    val whole = rounded.toLong()
    val frac = rounded - whole
    val friendlyFrac = when {
        frac < 0.06 -> ""
        abs(frac - 0.25) < 0.06 -> "1/4"
        abs(frac - 0.33) < 0.06 -> "1/3"
        abs(frac - 0.5) < 0.06 -> "1/2"
        abs(frac - 0.66) < 0.06 -> "2/3"
        abs(frac - 0.75) < 0.06 -> "3/4"
        else -> null
    }
    if (friendlyFrac != null) {
        return when {
            whole == 0L && friendlyFrac.isEmpty() -> "0"
            whole == 0L -> friendlyFrac
            friendlyFrac.isEmpty() -> whole.toString()
            else -> "$whole $friendlyFrac"
        }
    }
    return if (abs(rounded - whole) < 0.01) {
        whole.toString()
    } else {
        String.format(Locale.US, "%.1f", rounded).trimEnd('0').trimEnd('.')
    }
}
