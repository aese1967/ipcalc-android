package com.aese.ipcalc.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.aese.ipcalc.core.I18n
import com.aese.ipcalc.core.t
import java.util.Locale
import java.util.prefs.Preferences

internal val appPrefs: Preferences? = runCatching { Preferences.userRoot().node("pingscout-southdevs") }.getOrNull()

/** Idioma elegido (español o inglés). La primera vez sigue al idioma de Windows. */
object LangState {
    var english by mutableStateOf(load())
        private set

    init { I18n.english = english }

    private fun load(): Boolean {
        val saved = appPrefs?.get("lang", null)
        return if (saved != null) saved == "en" else !Locale.getDefault().language.equals("es", ignoreCase = true)
    }

    fun set(en: Boolean) {
        I18n.english = en
        english = en
        runCatching { appPrefs?.put("lang", if (en) "en" else "es"); appPrefs?.flush() }
    }
}

/** Botón "ES / EN" que va al lado del selector de temas. */
@Composable
internal fun LanguagePicker() {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(if (LangState.english) "EN" else "ES", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(false to "Español", true to "English").forEach { (en, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    trailingIcon = { if (LangState.english == en) Icon(Icons.Filled.Check, null) },
                    onClick = { LangState.set(en); open = false },
                )
            }
        }
    }
}

/** Tamaño, posición y estado (maximizada) de la ventana, para abrirla igual la próxima vez. */
object WindowPrefs {
    fun initial(): WindowState {
        val w = appPrefs?.getInt("win.w", 0) ?: 0
        val h = appPrefs?.getInt("win.h", 0) ?: 0
        val x = appPrefs?.getInt("win.x", Int.MIN_VALUE) ?: Int.MIN_VALUE
        val y = appPrefs?.getInt("win.y", Int.MIN_VALUE) ?: Int.MIN_VALUE
        val max = appPrefs?.getBoolean("win.max", false) ?: false
        val screen = runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()
        val size = if (w >= 700 && h >= 500) DpSize(w.dp, h.dp)
        else DpSize(minOf(1280, screen?.width ?: 1280).dp, minOf(940, screen?.height ?: 940).dp)
        val onScreen = screen != null && x != Int.MIN_VALUE && x in (screen.x - 50)..(screen.x + screen.width - 200) &&
            y in screen.y..(screen.y + screen.height - 100)
        return WindowState(
            placement = if (max) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = if (onScreen) WindowPosition(x.dp, y.dp) else WindowPosition(androidx.compose.ui.Alignment.Center),
            size = size,
        )
    }

    fun save(s: WindowState) {
        runCatching {
            val p = appPrefs ?: return
            p.putBoolean("win.max", s.placement == WindowPlacement.Maximized)
            if (s.placement == WindowPlacement.Floating) {
                p.putInt("win.w", s.size.width.value.toInt()); p.putInt("win.h", s.size.height.value.toInt())
                val pos = s.position
                if (pos is WindowPosition.Absolute) { p.putInt("win.x", pos.x.value.toInt()); p.putInt("win.y", pos.y.value.toInt()) }
            }
            p.flush()
        }
    }
}

/** Modo de capturas de pantalla (datos de ejemplo, sin tocar la red ni los puertos). */
internal object Demo {
    @Volatile var on = false
}

/** Título de la pestaña Ayuda (sirve para abrirla desde otras pantallas). */
internal val HELP_TITLE: String get() = t("Ayuda", "Help")
