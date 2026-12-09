package local.vkprototype.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Dark palette follows the design reference: navy-black surfaces, a blue accent and a tinted current row.
private val darkColors = darkColorScheme(
    primary = Color(0xFF3A80FA),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF202537),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFF8FB4FF),
    onSecondary = Color(0xFF0D1B33),
    background = Color(0xFF111216),
    onBackground = Color(0xFFF2F3F7),
    surface = Color(0xFF111216),
    onSurface = Color(0xFFF2F3F7),
    surfaceVariant = Color(0xFF2E2E3F),
    onSurfaceVariant = Color(0xFFA7ACBD),
    surfaceContainerLowest = Color(0xFF0C0D10),
    surfaceContainerLow = Color(0xFF121318),
    surfaceContainer = Color(0xFF16171D),
    surfaceContainerHigh = Color(0xFF1A1C24),
    surfaceContainerHighest = Color(0xFF242532),
    outline = Color(0xFF4A4E60),
    outlineVariant = Color(0xFF26283A),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3B0907),
    errorContainer = Color(0xFF4A1F22),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val lightColors = lightColorScheme(
    primary = Color(0xFF2F6FE8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3ECFD),
    onPrimaryContainer = Color(0xFF0F2A5C),
    secondary = Color(0xFF3D5A8F),
    onSecondary = Color.White,
    background = Color(0xFFF6F7FA),
    onBackground = Color(0xFF15171C),
    surface = Color(0xFFF6F7FA),
    onSurface = Color(0xFF15171C),
    surfaceVariant = Color(0xFFD9DDE8),
    onSurfaceVariant = Color(0xFF5B6275),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF1F3F7),
    surfaceContainer = Color(0xFFECEFF4),
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE4E7EE),
    outline = Color(0xFF8B91A3),
    outlineVariant = Color(0xFFDDE1E9),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val appTypography = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val appShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
internal fun AppTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(if (dark) darkColors else lightColors, appShapes, appTypography, content)
