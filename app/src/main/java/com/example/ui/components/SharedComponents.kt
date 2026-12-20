package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DinnerDining
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FreeBreakfast
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RamenDining
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.Recipe
import com.example.model.SourcePlatform
import com.example.ui.theme.FacebookBlue
import com.example.ui.theme.FacebookContainer
import com.example.ui.theme.FacebookContainerDark
import com.example.ui.theme.InstagramBerry
import com.example.ui.theme.InstagramContainer
import com.example.ui.theme.InstagramContainerDark
import com.example.ui.theme.SageBasil
import com.example.ui.theme.SageContainer
import com.example.ui.theme.SageContainerDark
import com.example.ui.theme.TikTokContainer
import com.example.ui.theme.TikTokContainerDark
import com.example.ui.theme.TikTokInk

fun categoryIconFor(iconKey: String): ImageVector = when (iconKey.lowercase()) {
    "free_breakfast" -> Icons.Rounded.FreeBreakfast
    "restaurant" -> Icons.Rounded.Restaurant
    "dinner_dining" -> Icons.Rounded.DinnerDining
    "bakery_dining" -> Icons.Rounded.BakeryDining
    "eco" -> Icons.Rounded.Eco
    "bolt" -> Icons.Rounded.Bolt
    "local_cafe" -> Icons.Rounded.LocalCafe
    "local_fire_department" -> Icons.Rounded.LocalFireDepartment
    "soup_kitchen" -> Icons.Rounded.SoupKitchen
    "ramen_dining" -> Icons.Rounded.RamenDining
    "bookmark" -> Icons.Rounded.Bookmark
    else -> Icons.Rounded.Restaurant
}

@Composable
fun platformColors(platform: SourcePlatform): Pair<Color, Color> {
    val isDark = isSystemInDarkTheme()
    return when (platform) {
        SourcePlatform.TIKTOK -> if (isDark) {
            TikTokContainerDark to Color(0xFFF1F2F6)
        } else {
            TikTokContainer to TikTokInk
        }
        SourcePlatform.INSTAGRAM -> if (isDark) {
            InstagramContainerDark to Color(0xFFFBB3D2)
        } else {
            InstagramContainer to InstagramBerry
        }
        SourcePlatform.FACEBOOK -> if (isDark) {
            FacebookContainerDark to Color(0xFFA8CCFE)
        } else {
            FacebookContainer to FacebookBlue
        }
        SourcePlatform.VIDEO_LOCAL -> if (isDark) {
            SageContainerDark to Color(0xFFAAD7B9)
        } else {
            SageContainer to SageBasil
        }
        SourcePlatform.MANUAL -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
}

fun platformIcon(platform: SourcePlatform): ImageVector = when (platform) {
    SourcePlatform.TIKTOK -> Icons.Rounded.MusicNote
    SourcePlatform.INSTAGRAM -> Icons.Rounded.PhotoCamera
    SourcePlatform.FACEBOOK -> Icons.Rounded.Public
    SourcePlatform.VIDEO_LOCAL -> Icons.Rounded.VideoLibrary
    SourcePlatform.MANUAL -> Icons.Rounded.EditNote
}

@Composable
fun PlatformBadge(
    platform: SourcePlatform,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = platformColors(platform)
    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = platformIcon(platform),
                contentDescription = null,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = platform.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun RecipeCard(
    recipe: Recipe,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("recipe_card_${recipe.id}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp, pressedElevation = 3.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Thumbnail with warm culinary gradient fallback
            Box(
                modifier = Modifier
                    .size(94.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.tertiaryContainer
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (recipe.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = recipe.thumbnailUrl,
                        contentDescription = stringResource(R.string.cd_recipe_thumbnail),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (recipe.platformEnum != SourcePlatform.MANUAL) {
                            Icons.Rounded.PlayCircle
                        } else {
                            Icons.Rounded.Restaurant
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PlatformBadge(platform = recipe.platformEnum)
                    Text(
                        text = recipe.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = recipe.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = "${recipe.totalTimeMinutes} min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "• ${recipe.ingredients.size} ing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• ${recipe.difficulty}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.testTag("recipe_fav_button_${recipe.id}")
            ) {
                Icon(
                    imageVector = if (recipe.favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (recipe.favorite) {
                        stringResource(R.string.cd_favorite_remove)
                    } else {
                        stringResource(R.string.cd_favorite_add)
                    },
                    tint = if (recipe.favorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun EmptyRecipesState(
    isFiltered: Boolean,
    onImportClick: () -> Unit,
    onManualClick: () -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AsyncImage(
            model = R.drawable.img_empty_recipes,
            contentDescription = stringResource(R.string.cd_empty_recipes),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(28.dp))
        )
        Spacer(Modifier.height(22.dp))
        Text(
            text = if (isFiltered) {
                "No encontramos recetas aquí"
            } else {
                "Tu cuaderno está listo"
            },
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (isFiltered) {
                "Prueba con otra búsqueda o quita el filtro de categoría para ver todas tus recetas."
            } else {
                "Comparte o pega un enlace de TikTok, Instagram o Facebook y nuestra IA extraerá ingredientes y pasos por ti."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        if (isFiltered) {
            Button(
                onClick = onClearFilters,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .height(50.dp)
                    .testTag("empty_clear_filters_button")
            ) {
                Text("Ver todas las recetas")
            }
        } else {
            Button(
                onClick = onImportClick,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("empty_import_video_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Importar mi primer video")
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onManualClick,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("empty_manual_recipe_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Escribir receta manualmente")
            }
        }
    }
}

@Composable
fun BrandMark(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = R.drawable.img_app_icon_fg,
            contentDescription = stringResource(R.string.cd_app_logo),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}
