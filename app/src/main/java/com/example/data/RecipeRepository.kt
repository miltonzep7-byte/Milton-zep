package com.example.data

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.model.Category
import com.example.model.DifficultyLevel
import com.example.model.Recipe
import com.example.model.RecipeDraft
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class RecipeRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Debes iniciar sesión con Google para continuar.")
    }

    fun observeRecipes(userId: String): Flow<List<Recipe>> = flow {
        require(userId.isNotBlank()) { "El identificador de usuario no puede estar vacío." }
        val path = "users/$userId/recipes"
        emitAll(
            db.collection("users").document(userId).collection("recipes")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Recipe::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCategories(userId: String): Flow<List<Category>> = flow {
        require(userId.isNotBlank()) { "El identificador de usuario no puede estar vacío." }
        val path = "users/$userId/categories"
        emitAll(
            db.collection("users").document(userId).collection("categories")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Category::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.name.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveRecipe(userId: String, draft: RecipeDraft): Result<String> {
        var docPath = "users/$userId/recipes"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "La sesión activa cambió. Intenta de nuevo." }
            val cleanTitle = draft.title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "El título de la receta es obligatorio." }
            val cleanCategory = draft.category.trim().ifEmpty { "Comidas" }.take(60)
            val cleanIngredients = draft.ingredients.map { it.trim() }.filter { it.isNotEmpty() }.take(100)
            val cleanSteps = draft.steps.map { it.trim() }.filter { it.isNotEmpty() }.take(100)

            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "title" to cleanTitle,
                "summary" to draft.summary.trim().take(400),
                "sourcePlatform" to draft.sourcePlatform.name,
                "category" to cleanCategory,
                "prepTimeMinutes" to draft.prepTimeMinutes.coerceIn(0, 1440).toLong(),
                "cookTimeMinutes" to draft.cookTimeMinutes.coerceIn(0, 1440).toLong(),
                "servings" to draft.servings.coerceIn(1, 100).toLong(),
                "difficulty" to DifficultyLevel.normalize(draft.difficulty),
                "ingredients" to cleanIngredients,
                "steps" to cleanSteps,
                "favorite" to draft.favorite,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            // Keep optional strings bounded and clean; omit empty strings on create or store bounded value on update
            val cleanUrl = draft.sourceUrl.trim().take(1000)
            val cleanTips = draft.tips.trim().take(1000)
            val cleanAuthor = draft.authorHandle.trim().take(100)
            val cleanThumb = draft.thumbnailUrl.trim().take(1500)
            if (cleanUrl.isNotEmpty() || draft.id != null) payload["sourceUrl"] = cleanUrl
            if (cleanTips.isNotEmpty() || draft.id != null) payload["tips"] = cleanTips
            if (cleanAuthor.isNotEmpty() || draft.id != null) payload["authorHandle"] = cleanAuthor
            if (cleanThumb.isNotEmpty() || draft.id != null) payload["thumbnailUrl"] = cleanThumb

            val collection = db.collection("users").document(uid).collection("recipes")
            if (draft.id.isNullOrBlank()) {
                val docRef = collection.document()
                docPath = docRef.path
                payload["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(payload).await()
                Result.success(docRef.id)
            } else {
                val docRef = collection.document(draft.id)
                docPath = docRef.path
                // Partial update preserves immutable userId & createdAt
                payload.remove("userId")
                docRef.update(payload).await()
                Result.success(draft.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val op = if (draft.id.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE
            handleFirestoreError(e, op, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(userId: String, recipeId: String, newFavorite: Boolean): Result<Unit> {
        val docPath = "users/$userId/recipes/$recipeId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "La sesión activa cambió. Intenta de nuevo." }
            require(recipeId.isNotBlank()) { "Receta no válida." }
            db.collection("users").document(uid).collection("recipes").document(recipeId)
                .update(
                    mapOf(
                        "favorite" to newFavorite,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteRecipe(userId: String, recipeId: String): Result<Unit> {
        val docPath = "users/$userId/recipes/$recipeId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "La sesión activa cambió. Intenta de nuevo." }
            require(recipeId.isNotBlank()) { "Receta no válida." }
            db.collection("users").document(uid).collection("recipes").document(recipeId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addCategory(userId: String, name: String, iconKey: String): Result<String> {
        var docPath = "users/$userId/categories"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "La sesión activa cambió. Intenta de nuevo." }
            val cleanName = name.trim().take(40)
            require(cleanName.isNotEmpty()) { "Escribe un nombre para la categoría." }
            val cleanIcon = iconKey.trim().ifEmpty { "bookmark" }.take(40)
            val docRef = db.collection("users").document(uid).collection("categories").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "name" to cleanName,
                "iconKey" to cleanIcon,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCategory(userId: String, categoryId: String): Result<Unit> {
        val docPath = "users/$userId/categories/$categoryId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "La sesión activa cambió. Intenta de nuevo." }
            require(categoryId.isNotBlank()) { "Categoría no válida." }
            db.collection("users").document(uid).collection("categories").document(categoryId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
