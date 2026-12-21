package com.ebookreader.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private fun AppColorPalette.toMaterialColorScheme(darkTheme: Boolean): ColorScheme =
    if (darkTheme) {
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accentContainer,
            onPrimaryContainer = onAccentContainer,
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = surfaceElevated,
            onSecondaryContainer = textPrimary,
            background = background,
            onBackground = textPrimary,
            surface = surfacePrimary,
            onSurface = textPrimary,
            surfaceVariant = surfaceElevated,
            onSurfaceVariant = textSecondary,
            outline = divider,
            outlineVariant = divider,
            error = danger,
            onError = onDanger,
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accentContainer,
            onPrimaryContainer = onAccentContainer,
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = surfaceElevated,
            onSecondaryContainer = textPrimary,
            background = background,
            onBackground = textPrimary,
            surface = surfacePrimary,
            onSurface = textPrimary,
            surfaceVariant = surfaceElevated,
            onSurfaceVariant = textSecondary,
            outline = divider,
            outlineVariant = divider,
            error = danger,
            onError = onDanger,
        )
    }

/** 「已阅 / 置顶」专属标签胶囊配色，自动跟随当前 EBookReaderTheme 深浅调色盘。 */
data class ReadTagChipColors(
    val container: Color,
    val label: Color,
    val selectedContainer: Color,
    val selectedLabel: Color,
)

@Composable
fun readTagChipColors(): ReadTagChipColors {
    val palette = EBookTheme.colors
    return ReadTagChipColors(
        container = palette.specialTagBg,
        label = palette.specialTagText,
        selectedContainer = palette.specialTagSelectedBg,
        selectedLabel = palette.specialTagSelectedText,
    )
}

/** 业务组件读取设计令牌的统一入口（如 `EBookTheme.colors.textSecondary`、`EBookTheme.radius.bookCover`）。 */
object EBookTheme {
    val colors: AppColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current

    val radius: AppRadius get() = AppRadius
    val spacing: AppSpacing get() = AppSpacing
    val typography: AppTypography get() = AppTypography
}

@Composable
fun EBookReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val appColors = if (darkTheme) DarkColorTokens else LightColorTokens
    val colorScheme = appColors.toMaterialColorScheme(darkTheme)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalAppColors provides appColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography.materialTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
