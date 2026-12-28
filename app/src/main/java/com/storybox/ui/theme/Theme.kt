package com.storybox.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val StoryLightColorScheme = lightColorScheme(
    primary = StoryPrimary,
    onPrimary = StoryOnPrimary,
    primaryContainer = StoryPrimaryContainer,
    onPrimaryContainer = StoryOnPrimaryContainer,
    secondary = StorySecondary,
    onSecondary = StoryOnSecondary,
    secondaryContainer = StorySecondaryContainer,
    onSecondaryContainer = StoryOnSecondaryContainer,
    tertiary = StoryTertiary,
    onTertiary = StoryOnTertiary,
    tertiaryContainer = StoryTertiaryContainer,
    onTertiaryContainer = StoryOnTertiaryContainer,
    error = StoryError,
    onError = StoryOnError,
    errorContainer = StoryErrorContainer,
    onErrorContainer = StoryOnErrorContainer,
    background = StoryBackground,
    onBackground = StoryOnBackground,
    surface = StorySurface,
    onSurface = StoryOnSurface,
    surfaceVariant = StorySurfaceVariant,
    onSurfaceVariant = StoryOnSurfaceVariant,
    outline = StoryOutline,
    surfaceContainer = StorySurfaceContainer,
    surfaceContainerHigh = StorySurfaceContainerHigh
)

@Composable
fun StoryBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StoryLightColorScheme,
        typography = Typography,
        content = content
    )
}
