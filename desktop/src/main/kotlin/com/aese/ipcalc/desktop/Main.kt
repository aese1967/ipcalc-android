package com.aese.ipcalc.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.Lan
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import com.aese.ipcalc.core.t
import kotlinx.coroutines.delay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.aese.ipcalc.scan.NetworkController
import com.aese.ipcalc.ui.App
import com.aese.ipcalc.ui.ExtraTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/** Botón de la barra superior para elegir uno de los 4 temas de color. */
@Composable
internal fun ThemePicker() {
    val current = ThemeState.current
    val onPick: (AppTheme) -> Unit = { ThemeState.set(it) }
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.Palette, contentDescription = t("Tema de color", "Color theme")) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            AppTheme.entries.forEach { t ->
                DropdownMenuItem(
                    text = { Text(t.title) },
                    leadingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(18.dp).background(t.background, CircleShape)
                                    .border(4.dp, t.swatch, CircleShape)
                            )
                        }
                    },
                    trailingIcon = { if (t == current) Icon(Icons.Filled.Check, null) },
                    onClick = { onPick(t); open = false },
                )
            }
        }
    }
}

fun main() = application {
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    val platform = remember { DesktopPlatform() }
    val controller = remember { NetworkController(platform, scope) }
    val deep = remember {
        DeepScanController(scope) { runCatching { platform.readLocal() }.getOrNull() }
    }
    val theme = ThemeState.current
    val internet = remember { InternetController(scope) { runCatching { platform.readLocal()?.gateway }.getOrNull() } }
    val serial = remember { SerialController(scope) }
    val connections = remember { ConnectionsController(scope) }
    val tabState = remember { mutableStateOf(0) }
    val windowState = remember { WindowPrefs.initial() }
    LaunchedEffect(windowState) {
        snapshotFlow { Triple(windowState.size, windowState.position, windowState.placement) }
            .collect { delay(800); WindowPrefs.save(windowState) }
    }
    DisposableEffect(Unit) {
        onDispose {
            deep.dispose()
            internet.dispose()
            serial.dispose()
            connections.dispose()
            WindowPrefs.save(windowState)
            DesktopNotifier.dispose()
            controller.dispose()
            scope.cancel()
        }
    }
    var closing by remember { mutableStateOf(false) }
    Window(
        onCloseRequest = {
            if (closing) {
                // ya se está cerrando
            } else if (deep.networkModified) {
                // Dejar la red como estaba antes de salir (Windows pide permiso de administrador)
                closing = true
                scope.launch {
                    withContext(Dispatchers.IO) { deep.restoreBlocking() }
                    exitApplication()
                }
            } else exitApplication()
        },
        title = "$APP_NAME  ·  v$APP_VERSION",
        icon = hqPainter("icon.png"),
        state = windowState,
    ) {
        MaterialTheme(colorScheme = theme.scheme) {
            CompositionLocalProvider(LocalAppTheme provides theme) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (closing) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(t("Restaurando tu configuración de red antes de cerrar…\nAcepta el permiso de administrador si Windows lo pide.", "Restoring your network settings before closing…\nAccept the administrator prompt if Windows shows it."))
                        }
                    } else {
                        PingScoutTabs(controller, deep, internet, serial, connections, tabState)
                    }
                }
            }
        }
    }
}

/** Todas las pestañas de la app (se usa en la ventana y en las capturas de pantalla). */
@Composable
internal fun PingScoutTabs(
    controller: NetworkController,
    deep: DeepScanController,
    internet: InternetController,
    serial: SerialController,
    connections: ConnectionsController,
    tabState: androidx.compose.runtime.MutableState<Int>,
) {
    val english = LangState.english
    val first = remember(english) {
        listOf(
            ExtraTab(t("Buscar todos los equipos", "Find all devices"), t("Buscar", "Find"), Icons.Filled.TravelExplore) { nav ->
                DeepScanScreen(deep, controller, nav, onHelp = { nav.openTab(HELP_TITLE) })
            },
            ExtraTab("Internet", "Internet", Icons.Filled.Speed) { InternetScreen(internet) },
            ExtraTab(t("Conexiones del PC", "PC connections"), t("Conexiones", "Connections"), Icons.Filled.Lan) {
                ConnectionsScreen(connections)
            },
        )
    }
    val last = remember(english) {
        listOf(
            ExtraTab(t("Puerto serie (RS-232)", "Serial port (RS-232)"), t("Puerto serie", "Serial port"), Icons.Filled.Cable) { SerialScreen(serial) },
            ExtraTab(HELP_TITLE, HELP_TITLE, Icons.AutoMirrored.Filled.HelpOutline) { HelpScreen() },
        )
    }
    key(english) {
        App(controller, extraFirst = first, extraLast = last, showTopBar = false, tabState = tabState)
    }
}
