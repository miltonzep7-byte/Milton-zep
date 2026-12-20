package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.configureAppCheck
import com.example.core.signOutUser
import com.example.data.RecipeAiExtractor
import com.example.data.RecipeRepository
import com.example.data.SocialVideoExtractor
import com.example.model.RecipeDraft
import com.example.ui.DataUiState
import com.example.ui.MainViewModel
import com.example.ui.PendingSharePayload
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CategoriesScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImportScreen
import com.example.ui.screens.RecipeDetailScreen
import com.example.ui.screens.RecipeEditorScreen
import com.example.ui.theme.SazonTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    RECIPES(R.string.nav_recipes, Icons.Rounded.Book, Icons.Outlined.Book, "nav_recipes"),
    IMPORT(R.string.nav_import, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_import"),
    CATEGORIES(R.string.nav_categories, Icons.Rounded.GridView, Icons.Outlined.GridView, "nav_categories")
}

private sealed interface ActiveOverlay {
    data object None : ActiveOverlay
    data class Detail(val recipeId: String) : ActiveOverlay
    data class Editor(val draft: RecipeDraft, val returnToDetailId: String? = null) : ActiveOverlay
}

class MainActivity : ComponentActivity() {

    private var pendingShareState by mutableStateOf<PendingSharePayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // CRITICAL: Configure App Check with launch intent BEFORE Compose UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        pendingShareState = extractSharePayload(intent)
        enableEdgeToEdge()

        setContent {
            SazonTheme {
                SazonAppRoot(
                    pendingShare = pendingShareState,
                    onConsumePendingShare = { pendingShareState = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharePayload(intent)?.let { payload ->
            pendingShareState = payload
        }
    }

    private fun extractSharePayload(intent: Intent?): PendingSharePayload? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val type = intent.type.orEmpty()
        return when {
            type.startsWith("video/") -> {
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (uri != null || !text.isNullOrBlank()) {
                    PendingSharePayload(text = text, videoUri = uri)
                } else {
                    null
                }
            }
            type.startsWith("text/") -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                if (!text.isNullOrEmpty()) PendingSharePayload(text = text) else null
            }
            else -> null
        }
    }
}

@Composable
private fun SazonAppRoot(
    pendingShare: PendingSharePayload?,
    onConsumePendingShare: () -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        // Key composition AND ViewModel strictly by UID so account switches tear down listeners cleanly
        key(user.uid) {
            val viewModel: MainViewModel = viewModel(
                key = user.uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        MainViewModel(
                            repository = RecipeRepository(db),
                            videoExtractor = SocialVideoExtractor(app.applicationContext),
                            aiExtractor = RecipeAiExtractor(),
                            currentUserId = user.uid
                        )
                    }
                }
            )
            AuthenticatedAppShell(
                viewModel = viewModel,
                userName = user.displayName,
                userEmail = user.email,
                pendingShare = pendingShare,
                onConsumePendingShare = onConsumePendingShare
            )
        }
    }
}

@Composable
private fun AuthenticatedAppShell(
    viewModel: MainViewModel,
    userName: String?,
    userEmail: String?,
    pendingShare: PendingSharePayload?,
    onConsumePendingShare: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val recipesState by viewModel.recipesState.collectAsStateWithLifecycle()
    val categories by viewModel.categoryDisplayItems.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val snackbarMsg by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(AppTab.RECIPES) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var overlay by remember { mutableStateOf<ActiveOverlay>(ActiveOverlay.None) }

    // Switch straight to Import tab when a TikTok/Instagram/Facebook share Intent arrives
    LaunchedEffect(pendingShare) {
        if (pendingShare != null) {
            overlay = ActiveOverlay.None
            currentTab = AppTab.IMPORT
        }
    }

    LaunchedEffect(snackbarMsg) {
        snackbarMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    when (val activeOverlay = overlay) {
        is ActiveOverlay.Detail -> {
            val allRecipes = (recipesState as? DataUiState.Success)?.data.orEmpty()
            val recipe = allRecipes.firstOrNull { it.id == activeOverlay.recipeId }
            if (recipe == null) {
                overlay = ActiveOverlay.None
            } else {
                RecipeDetailScreen(
                    recipe = recipe,
                    onBack = { overlay = ActiveOverlay.None },
                    onEdit = {
                        overlay = ActiveOverlay.Editor(
                            draft = RecipeDraft.fromRecipe(recipe),
                            returnToDetailId = recipe.id
                        )
                    },
                    onDelete = {
                        viewModel.deleteRecipe(recipe.id) {
                            overlay = ActiveOverlay.None
                        }
                    },
                    onToggleFavorite = { viewModel.toggleFavorite(recipe) }
                )
            }
        }

        is ActiveOverlay.Editor -> {
            RecipeEditorScreen(
                initialDraft = activeOverlay.draft,
                categories = categories,
                isSaving = isSaving,
                onBack = {
                    val returnId = activeOverlay.returnToDetailId
                    overlay = if (returnId != null) {
                        ActiveOverlay.Detail(returnId)
                    } else {
                        ActiveOverlay.None
                    }
                },
                onSave = { updatedDraft ->
                    viewModel.saveRecipe(updatedDraft) { savedId ->
                        viewModel.resetImportState()
                        overlay = ActiveOverlay.Detail(savedId)
                    }
                }
            )
        }

        is ActiveOverlay.None -> {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useRail) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                AppTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        },
                                        label = { Text(stringResource(tab.labelRes)) },
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                AppTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        },
                                        label = { Text(stringResource(tab.labelRes)) },
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            Crossfade(targetState = currentTab, label = "tab_crossfade") { tab ->
                                when (tab) {
                                    AppTab.RECIPES -> HomeScreen(
                                        recipesState = recipesState,
                                        categories = categories,
                                        selectedCategory = selectedCategory,
                                        onSelectCategory = { selectedCategory = it },
                                        onRecipeClick = { recipe ->
                                            overlay = ActiveOverlay.Detail(recipe.id)
                                        },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                                        onImportClick = { currentTab = AppTab.IMPORT },
                                        onManualClick = {
                                            overlay = ActiveOverlay.Editor(RecipeDraft())
                                        }
                                    )

                                    AppTab.IMPORT -> ImportScreen(
                                        importState = importState,
                                        categories = categories,
                                        isSaving = isSaving,
                                        pendingShare = pendingShare,
                                        onConsumePendingShare = onConsumePendingShare,
                                        onExtractUrl = viewModel::startExtractionFromUrl,
                                        onExtractLocalVideo = viewModel::startExtractionFromLocalVideo,
                                        onResetImport = viewModel::resetImportState,
                                        onSaveDraft = { draft ->
                                            viewModel.saveRecipe(draft) { savedId ->
                                                viewModel.resetImportState()
                                                overlay = ActiveOverlay.Detail(savedId)
                                            }
                                        },
                                        onEditDraft = { draft ->
                                            overlay = ActiveOverlay.Editor(draft)
                                        }
                                    )

                                    AppTab.CATEGORIES -> CategoriesScreen(
                                        categories = categories,
                                        userName = userName,
                                        userEmail = userEmail,
                                        onCategoryClick = { catName ->
                                            selectedCategory = catName
                                            currentTab = AppTab.RECIPES
                                        },
                                        onAddCategory = viewModel::addCategory,
                                        onDeleteCategory = viewModel::deleteCategory,
                                        onCreateManualRecipe = {
                                            overlay = ActiveOverlay.Editor(RecipeDraft())
                                        },
                                        onSignOut = {
                                            signOutUser(credentialManager, scope)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
