package com.aese.ipcalc.ui

import com.aese.ipcalc.core.t

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.aese.ipcalc.scan.NetworkController
import kotlinx.coroutines.launch

private data class Tab(val title: String, val label: String, val icon: ImageVector)

/** Acciones de navegación que pueden usar las pestañas extra de cada plataforma. */
class AppNav(val openPorts: (String) -> Unit, val openCalc: (String) -> Unit, val openTab: (String) -> Unit)

/** Pestaña adicional propia de una plataforma (por ejemplo, la detección en capa 2 de Windows). */
class ExtraTab(
    val title: String,
    val label: String,
    val icon: ImageVector,
    val content: @Composable (AppNav) -> Unit,
)

private val tabs get() = listOf(
    Tab(t("Calculadora IPv4", "IPv4 calculator"), "IPv4", Icons.Filled.Calculate),
    Tab(t("Calculadora IPv6", "IPv6 calculator"), "IPv6", Icons.Filled.Language),
    Tab(t("Subredes", "Subnets"), t("Subredes", "Subnets"), Icons.Filled.AccountTree),
    Tab(t("Escáner de red", "Network scanner"), t("Escáner", "Scanner"), Icons.Filled.WifiFind),
    Tab(t("Herramientas", "Tools"), t("Herram.", "Tools"), Icons.Filled.Build),
)

private const val TOOLS = 4
private const val CALC = 0

/**
 * [extraFirst] se muestran antes de las pestañas comunes (la primera es la inicial),
 * [extraLast] después.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(
    controller: NetworkController,
    extraFirst: List<ExtraTab> = emptyList(),
    extraLast: List<ExtraTab> = emptyList(),
    topActions: @Composable RowScope.() -> Unit = {},
    showTopBar: Boolean = true,
    tabState: MutableState<Int>? = null,
) {
    val shift = extraFirst.size
    val all: List<Tab> = extraFirst.map { Tab(it.title, it.label, it.icon) } + tabs + extraLast.map { Tab(it.title, it.label, it.icon) }
    val ownTab = rememberSaveable { mutableStateOf(0) }
    var tab by (tabState ?: ownTab)
    var toolsHost by rememberSaveable { mutableStateOf<String?>(null) }
    var calcInput by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notify: (String) -> Unit = { msg ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }
    val nav = remember(shift) {
        AppNav(
            openPorts = { ip -> toolsHost = ip; tab = shift + TOOLS },
            openCalc = { cidr -> calcInput = cidr; tab = shift + CALC },
            openTab = { title -> all.indexOfFirst { it.title == title }.takeIf { it >= 0 }?.let { tab = it } },
        )
    }

    CompositionLocalProvider(LocalNotify provides notify) {
        Scaffold(
            topBar = { if (showTopBar) TopAppBar(title = { Text(all[tab].title) }, actions = topActions) },
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    all.forEachIndexed { i, t ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Icon(t.icon, contentDescription = t.title) },
                            label = { Text(t.label) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when {
                    tab < shift -> extraFirst[tab].content(nav)
                    tab >= shift + tabs.size -> extraLast[tab - shift - tabs.size].content(nav)
                    else -> when (tab - shift) {
                        0 -> key(calcInput) { Ipv4Screen(calcInput) }
                        1 -> Ipv6Screen()
                        2 -> SubnetScreen()
                        3 -> ScannerScreen(
                            controller,
                            onOpenPorts = nav.openPorts,
                            onCalc = nav.openCalc,
                        )
                        else -> ToolsScreen(controller, toolsHost) { toolsHost = null }
                    }
                }
            }
        }
    }
}
