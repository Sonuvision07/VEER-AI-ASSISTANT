package app.shilex.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun c(hex: Long) = Color(0xFF000000 or hex)

private val MatrixDark = darkColorScheme(
    primary = c(0x3DFF7A), onPrimary = c(0x00210B), primaryContainer = c(0x0A2A15), onPrimaryContainer = c(0xB8FFCF),
    secondary = c(0x7FBF95), tertiary = c(0xFFD54F),
    background = c(0x040B06), onBackground = c(0xDDF5E4), surface = c(0x040B06), onSurface = c(0xDDF5E4),
    surfaceVariant = c(0x0A1A10), onSurfaceVariant = c(0x8DB39B), surfaceContainer = c(0x08140C),
    outline = c(0x1D5A2F), outlineVariant = c(0x123A20), error = c(0xFF8A80),
)

private val MatrixLight = lightColorScheme(
    primary = c(0x007A33), onPrimary = Color.White, primaryContainer = c(0xC9F5D8), onPrimaryContainer = c(0x00391A),
    secondary = c(0x4A6B56), tertiary = c(0x8A6A00),
    background = c(0xF2F8F4), onBackground = c(0x0E1A12), surface = c(0xF2F8F4), onSurface = c(0x0E1A12),
    surfaceVariant = c(0xFFFFFF), onSurfaceVariant = c(0x55695B), surfaceContainer = c(0xFFFFFF),
    outline = c(0xC5D8CC), outlineVariant = c(0xDCE9E0), error = c(0xB3261E),
)

private val IvoryDark = darkColorScheme(
    primary = c(0xE6B422), onPrimary = c(0x2A1F00), primaryContainer = c(0x3D2F08), onPrimaryContainer = c(0xFFE9A8),
    secondary = c(0xC9B88A), tertiary = c(0xFF9D2E),
    background = c(0x100E0A), onBackground = c(0xF2EBDD), surface = c(0x100E0A), onSurface = c(0xF2EBDD),
    surfaceVariant = c(0x1B1812), onSurfaceVariant = c(0xA39A85), surfaceContainer = c(0x16130E),
    outline = c(0x3A3322), outlineVariant = c(0x28231A), error = c(0xFF8A80),
)

private val IvoryLight = lightColorScheme(
    primary = c(0x9C7400), onPrimary = Color.White, primaryContainer = c(0xF6E7B5), onPrimaryContainer = c(0x3B2C00),
    secondary = c(0x6B5E3A), tertiary = c(0x8A4B00),
    background = c(0xF6F3EC), onBackground = c(0x1A1A1A), surface = c(0xF6F3EC), onSurface = c(0x1A1A1A),
    surfaceVariant = c(0xFFFFFF), onSurfaceVariant = c(0x6E6554), surfaceContainer = c(0xFFFFFF),
    outline = c(0xDDD5C0), outlineVariant = c(0xEAE4D3), error = c(0xB3261E),
)

private val PearlLight = lightColorScheme(
    primary = c(0x5B3FE0), onPrimary = Color.White, primaryContainer = c(0xE6E3FF), onPrimaryContainer = c(0x1E1566),
    secondary = c(0x5A5F7A), tertiary = c(0xB0286B),
    background = c(0xFBF8FF), onBackground = c(0x1B1730), surface = c(0xFBF8FF), onSurface = c(0x1B1730),
    surfaceVariant = c(0xFFFFFF), onSurfaceVariant = c(0x6A6985), surfaceContainer = c(0xFFFFFF),
    outline = c(0xDAD6F0), outlineVariant = c(0xEAE7F8), error = c(0xB3261E),
)

private val PearlDark = darkColorScheme(
    primary = c(0xA9B8FF), onPrimary = c(0x15125A), primaryContainer = c(0x2A2780), onPrimaryContainer = c(0xDDE1FF),
    secondary = c(0xB9BCD6), tertiary = c(0xFF8FC4),
    background = c(0x0E0F1F), onBackground = c(0xE8E8F8), surface = c(0x0E0F1F), onSurface = c(0xE8E8F8),
    surfaceVariant = c(0x171936), onSurfaceVariant = c(0xA3A5C6), surfaceContainer = c(0x131530),
    outline = c(0x34376A), outlineVariant = c(0x252852), error = c(0xFF8A80),
)

/** The orb's own four colours for each look. */
class OrbColors(val glow: Color, val body: Color, val light: Color, val deep: Color)

private val Type = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
)

private val Corners = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

/** The two looks. */
enum class LookName(val label: String) { Pearl("Pearl"), Matrix("Matrix Green"), Ivory("Ivory Gold") }

/** Dark, light, or whatever the phone is set to. */
enum class LookMode(val label: String) { System("Phone's setting"), Dark("Dark"), Light("Light") }

/** Pure choice logic, unit-tested. */
object LookRules {
    fun name(text: String?): LookName = LookName.values().firstOrNull { it.name == text } ?: LookName.Pearl
    fun mode(text: String?): LookMode = LookMode.values().firstOrNull { it.name == text } ?: LookMode.System
    fun dark(mode: LookMode, systemDark: Boolean): Boolean = when (mode) {
        LookMode.System -> systemDark
        LookMode.Dark -> true
        LookMode.Light -> false
    }
}

/** The chosen look, kept on this phone; changing it redraws the app at once. */
object LookState {
    var name by mutableStateOf(LookName.Pearl)
        private set
    var mode by mutableStateOf(LookMode.System)
        private set
    private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("look", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        name = LookRules.name(prefs(context).getString("name", null))
        mode = LookRules.mode(prefs(context).getString("mode", null))
    }

    fun choose(context: Context, newName: LookName = name, newMode: LookMode = mode) {
        name = newName
        mode = newMode
        prefs(context).edit().putString("name", newName.name).putString("mode", newMode.name).apply()
    }
}

@Composable
fun orbColors(): OrbColors {
    val dark = LookRules.dark(LookState.mode, isSystemInDarkTheme())
    return when (LookState.name) {
        LookName.Pearl -> if (dark) OrbColors(Color(0xFF8FA6FF), Color(0xFF5B6BFF), Color(0xFFDDE1FF), Color(0xFF22248A))
        else OrbColors(Color(0xFF7A5CFF), Color(0xFF6A8BFF), Color(0xFFC8D2FF), Color(0xFF3A2DB8))
        LookName.Matrix -> if (dark) OrbColors(Color(0xFF3DFF7A), Color(0xFF138A44), Color(0xFFB8FFCF), Color(0xFF063D1B))
        else OrbColors(Color(0xFF00A64A), Color(0xFF2FB866), Color(0xFF7FE3A5), Color(0xFF0B5A2A))
        LookName.Ivory -> if (dark) OrbColors(Color(0xFFE6B422), Color(0xFFC8962A), Color(0xFFFFE9A8), Color(0xFF6B4A00))
        else OrbColors(Color(0xFFC9951A), Color(0xFFDDAE3A), Color(0xFFFFE9A8), Color(0xFF8A6200))
    }
}

/** Follows the chosen look (Pearl, Matrix Green or Ivory Gold) and mode (dark, light or the phone's setting). */
@Composable
fun ShilexTheme(content: @Composable () -> Unit) {
    LookState.load(LocalContext.current)
    val dark = LookRules.dark(LookState.mode, isSystemInDarkTheme())
    val scheme = when (LookState.name) {
        LookName.Pearl -> if (dark) PearlDark else PearlLight
        LookName.Matrix -> if (dark) MatrixDark else MatrixLight
        LookName.Ivory -> if (dark) IvoryDark else IvoryLight
    }
    MaterialTheme(colorScheme = scheme, typography = Type, shapes = Corners, content = content)
}

// Short names the screens use; they follow light and dark mode.
val Accent: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val Background: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.background
val Surface: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceVariant
val Muted: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Warning: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.tertiary
