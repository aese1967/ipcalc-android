package com.aese.ipcalc.desktop

import com.aese.ipcalc.core.t
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import java.util.prefs.Preferences

/** Colores oficiales de PingScout. */
object Brand {
    val DeepBlue = Color(0xFF0A2540)
    val ElectricBlue = Color(0xFF007BFF)
    val Emerald = Color(0xFF00D084)
    val White = Color(0xFFFFFFFF)
}

/** Los 4 temas de color de la interfaz, basados en la paleta oficial. */
enum class AppTheme(private val es: String, val isDark: Boolean, val scheme: ColorScheme) {
    LIGHT(
        "Claro", false,
        lightColorScheme(
            primary = Brand.ElectricBlue, onPrimary = Brand.White,
            primaryContainer = Color(0xFFD6E8FF), onPrimaryContainer = Brand.DeepBlue,
            secondary = Color(0xFF00875A), onSecondary = Brand.White,
            secondaryContainer = Color(0xFFC8F5E3), onSecondaryContainer = Color(0xFF00382A),
            tertiary = Color(0xFF00875A), onTertiary = Brand.White,
            tertiaryContainer = Color(0xFFD3F8EA), onTertiaryContainer = Color(0xFF00382A),
            background = Color(0xFFF8FAFC), onBackground = Brand.DeepBlue,
            surface = Brand.White, onSurface = Brand.DeepBlue,
            surfaceVariant = Color(0xFFE2E8F0), onSurfaceVariant = Color(0xFF475569),
            surfaceContainerLow = Color(0xFFF1F5F9), surfaceContainer = Color(0xFFEDF2F7),
            outline = Color(0xFF94A3B8), outlineVariant = Color(0xFFCBD5E1),
        ),
    ),
    DARK(
        "Oscuro", true,
        darkColorScheme(
            primary = Brand.Emerald, onPrimary = Color(0xFF00281A),
            primaryContainer = Color(0xFF00573A), onPrimaryContainer = Color(0xFFB8F5DC),
            secondary = Color(0xFF5AA9FF), onSecondary = Color(0xFF002D5C),
            secondaryContainer = Color(0xFF123A66), onSecondaryContainer = Color(0xFFD6E8FF),
            tertiary = Color(0xFF5AA9FF), onTertiary = Color(0xFF002D5C),
            tertiaryContainer = Color(0xFF123A66), onTertiaryContainer = Color(0xFFD6E8FF),
            background = Brand.DeepBlue, onBackground = Color(0xFFE6EDF5),
            surface = Brand.DeepBlue, onSurface = Color(0xFFE6EDF5),
            surfaceVariant = Color(0xFF1E3A5C), onSurfaceVariant = Color(0xFFCBD5E1),
            surfaceContainerLow = Color(0xFF10304F), surfaceContainer = Color(0xFF14365A),
            outline = Color(0xFF64748B), outlineVariant = Color(0xFF2A4A6E),
        ),
    ),
    EMERALD(
        "Esmeralda", false,
        lightColorScheme(
            primary = Color(0xFF00875A), onPrimary = Brand.White,
            primaryContainer = Color(0xFFC8F5E3), onPrimaryContainer = Color(0xFF00382A),
            secondary = Brand.ElectricBlue, onSecondary = Brand.White,
            secondaryContainer = Color(0xFFD6E8FF), onSecondaryContainer = Brand.DeepBlue,
            tertiary = Brand.ElectricBlue, onTertiary = Brand.White,
            tertiaryContainer = Color(0xFFDCEBFF), onTertiaryContainer = Brand.DeepBlue,
            background = Color(0xFFF3FBF7), onBackground = Color(0xFF0B2B22),
            surface = Color(0xFFFAFFFC), onSurface = Color(0xFF0B2B22),
            surfaceVariant = Color(0xFFDCEFE6), onSurfaceVariant = Color(0xFF3F5A50),
            surfaceContainerLow = Color(0xFFE8F6EF), surfaceContainer = Color(0xFFE1F2EA),
            outline = Color(0xFF7FA595), outlineVariant = Color(0xFFBFDCCF),
        ),
    ),
    MIDNIGHT(
        "Medianoche", true,
        darkColorScheme(
            primary = Color(0xFF4DA3FF), onPrimary = Color(0xFF00213F),
            primaryContainer = Color(0xFF0B3D73), onPrimaryContainer = Color(0xFFD6E8FF),
            secondary = Brand.Emerald, onSecondary = Color(0xFF00281A),
            secondaryContainer = Color(0xFF004D33), onSecondaryContainer = Color(0xFFB8F5DC),
            tertiary = Brand.Emerald, onTertiary = Color(0xFF00281A),
            tertiaryContainer = Color(0xFF0E3B2E), onTertiaryContainer = Color(0xFFB8F5DC),
            background = Color(0xFF05080F), onBackground = Color(0xFFE2E8F0),
            surface = Color(0xFF05080F), onSurface = Color(0xFFE2E8F0),
            surfaceVariant = Color(0xFF1A2230), onSurfaceVariant = Color(0xFFB4BFCD),
            surfaceContainerLow = Color(0xFF0E1420), surfaceContainer = Color(0xFF131A28),
            outline = Color(0xFF5B677A), outlineVariant = Color(0xFF263042),
        ),
    );

    val title: String get() = when (this) {
        LIGHT -> t("Claro", "Light")
        DARK -> t("Oscuro", "Dark")
        EMERALD -> t("Esmeralda", "Emerald")
        MIDNIGHT -> t("Medianoche", "Midnight")
    }

    /** Color principal para mostrar en el selector. */
    val swatch: Color get() = scheme.primary
    val background: Color get() = scheme.background

    companion object {
        private val prefs: Preferences? = runCatching { Preferences.userRoot().node("pingscout-southdevs") }.getOrNull()

        fun load(): AppTheme = runCatching { valueOf(prefs?.get("theme", LIGHT.name) ?: LIGHT.name) }.getOrDefault(LIGHT)

        fun save(t: AppTheme) {
            runCatching { prefs?.put("theme", t.name); prefs?.flush() }
        }
    }
}

/** Tema activo, para elegir el logo claro u oscuro. */
val LocalAppTheme = staticCompositionLocalOf { AppTheme.LIGHT }

/**
 * Imagen de recursos con escalado de alta calidad. Por defecto Compose escala los PNG con
 * filtro "bajo" y los logos reducidos se ven pixelados.
 */
@androidx.compose.runtime.Composable
fun hqPainter(path: String): androidx.compose.ui.graphics.painter.Painter = androidx.compose.runtime.remember(path) {
    val bmp = AppTheme::class.java.classLoader.getResourceAsStream(path)!!.use { androidx.compose.ui.res.loadImageBitmap(it) }
    androidx.compose.ui.graphics.painter.BitmapPainter(bmp, filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
}

/** Tema elegido, compartido por toda la ventana. */
object ThemeState {
    var current by mutableStateOf(AppTheme.load())

    fun set(t: AppTheme) {
        current = t
        AppTheme.save(t)
    }
}
