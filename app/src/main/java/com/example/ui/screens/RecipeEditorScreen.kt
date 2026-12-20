package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CategoryDisplayItem
import com.example.model.DifficultyLevel
import com.example.model.RecipeDraft
import com.example.model.SourcePlatform

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeEditorScreen(
    initialDraft: RecipeDraft,
    categories: List<CategoryDisplayItem>,
    isSaving: Boolean,
    onBack: () -> Unit,
    onSave: (RecipeDraft) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var title by remember(initialDraft) { mutableStateOf(initialDraft.title) }
    var summary by remember(initialDraft) { mutableStateOf(initialDraft.summary) }
    var category by remember(initialDraft) { mutableStateOf(initialDraft.category.ifBlank { "Comidas" }) }
    var platform by remember(initialDraft) { mutableStateOf(initialDraft.sourcePlatform) }
    var sourceUrl by remember(initialDraft) { mutableStateOf(initialDraft.sourceUrl) }
    var authorHandle by remember(initialDraft) { mutableStateOf(initialDraft.authorHandle) }
    var prepText by remember(initialDraft) { mutableStateOf(initialDraft.prepTimeMinutes.toString()) }
    var cookText by remember(initialDraft) { mutableStateOf(initialDraft.cookTimeMinutes.toString()) }
    var servingsText by remember(initialDraft) { mutableStateOf(initialDraft.servings.toString()) }
    var difficulty by remember(initialDraft) { mutableStateOf(DifficultyLevel.normalize(initialDraft.difficulty)) }
    var tips by remember(initialDraft) { mutableStateOf(initialDraft.tips) }

    val ingredients = remember(initialDraft) {
        mutableStateListOf<String>().apply {
            if (initialDraft.ingredients.isEmpty()) add("") else addAll(initialDraft.ingredients)
        }
    }
    val steps = remember(initialDraft) {
        mutableStateListOf<String>().apply {
            if (initialDraft.steps.isEmpty()) add("") else addAll(initialDraft.steps)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (initialDraft.id == null) "Nueva receta" else "Editar receta",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text("Título de la receta *") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_title_input")
                )
            }

            item {
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it.take(400) },
                    label = { Text("Resumen corto") },
                    minLines = 2,
                    maxLines = 3,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Text("Categoría", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories, key = { it.name }) { cat ->
                        FilterChip(
                            selected = category.equals(cat.name, ignoreCase = true),
                            onClick = { category = cat.name },
                            label = { Text(cat.name) },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }
            }

            item {
                Text("Origen", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SourcePlatform.entries) { p ->
                        FilterChip(
                            selected = platform == p,
                            onClick = { platform = p },
                            label = { Text(p.label) },
                            shape = RoundedCornerShape(999.dp)
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = prepText,
                        onValueChange = { prepText = it.filter(Char::isDigit).take(4) },
                        label = { Text("Prep (min)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cookText,
                        onValueChange = { cookText = it.filter(Char::isDigit).take(4) },
                        label = { Text("Cocción (min)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = servingsText,
                        onValueChange = { servingsText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Porciones") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Text("Dificultad", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DifficultyLevel.allLabels.forEach { level ->
                        FilterChip(
                            selected = difficulty == level,
                            onClick = { difficulty = level },
                            label = { Text(level) },
                            shape = RoundedCornerShape(999.dp)
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = sourceUrl,
                        onValueChange = { sourceUrl = it.take(1000) },
                        label = { Text("Enlace original") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = authorHandle,
                    onValueChange = { authorHandle = it.take(100) },
                    label = { Text("Creador (@usuario)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Dynamic ingredients editor
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Ingredientes", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { ingredients.add("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Agregar ingrediente",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ingredients.forEachIndexed { idx, value ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = value,
                                onValueChange = { ingredients[idx] = it },
                                placeholder = { Text("Ej: 2 tomates maduros") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            if (ingredients.size > 1) {
                                IconButton(onClick = { ingredients.removeAt(idx) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Quitar ingrediente"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Dynamic steps editor
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pasos de preparación", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { steps.add("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Agregar paso",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    steps.forEachIndexed { idx, value ->
                        Row(verticalAlignment = Alignment.Top) {
                            OutlinedTextField(
                                value = value,
                                onValueChange = { steps[idx] = it },
                                label = { Text("Paso ${idx + 1}") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.weight(1f)
                            )
                            if (steps.size > 1) {
                                IconButton(onClick = { steps.removeAt(idx) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Quitar paso"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = tips,
                    onValueChange = { tips = it.take(1000) },
                    label = { Text("Consejo del chef (opcional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = {
                        val updated = initialDraft.copy(
                            title = title.trim(),
                            summary = summary.trim(),
                            category = category,
                            sourcePlatform = platform,
                            sourceUrl = sourceUrl.trim(),
                            authorHandle = authorHandle.trim(),
                            prepTimeMinutes = prepText.toIntOrNull()?.coerceIn(0, 1440) ?: 15,
                            cookTimeMinutes = cookText.toIntOrNull()?.coerceIn(0, 1440) ?: 20,
                            servings = servingsText.toIntOrNull()?.coerceIn(1, 100) ?: 4,
                            difficulty = difficulty,
                            ingredients = ingredients.map { it.trim() }.filter { it.isNotEmpty() },
                            steps = steps.map { it.trim() }.filter { it.isNotEmpty() },
                            tips = tips.trim()
                        )
                        onSave(updated)
                    },
                    enabled = !isSaving && title.trim().isNotEmpty(),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("editor_save_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isSaving) "Guardando…" else "Guardar receta")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
