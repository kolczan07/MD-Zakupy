package pl.mdinstal.zakupy

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Jasny wygląd hurtowni: białe karty na jasnoszarym tle, granatowe przyciski, niebieskie nazwy (tertiary). */
private val Colors = lightColorScheme(
    primary = Color(0xFF232A36),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E8F0),
    onPrimaryContainer = Color(0xFF232A36),
    secondaryContainer = Color(0xFFE9EDF3),
    onSecondaryContainer = Color(0xFF232A36),
    tertiary = Color(0xFF0B6BCB),
    onTertiary = Color.White,
    background = Color(0xFFF4F5F7),
    onBackground = Color(0xFF1B212C),
    surface = Color.White,
    onSurface = Color(0xFF1B212C),
    surfaceVariant = Color(0xFFEDEFF3),
    onSurfaceVariant = Color(0xFF5A6270),
    outline = Color(0xFF9AA3B2),
    outlineVariant = Color(0xFFD5D9E0),
    error = Color(0xFFD92D20),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val base = Typography()
private val AppTypography = Typography(
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = base.labelSmall.copy(fontSize = 11.sp),
)

@Composable
fun ZakupyTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = Colors,
    shapes = AppShapes,
    typography = AppTypography,
    content = content,
)
