package com.aese.ipcalc.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aese.ipcalc.desktop.l2.Pcap
import com.aese.ipcalc.ui.SectionCard

const val APP_NAME = "PingScout by SouthDevs"
const val APP_VERSION = "1.3.0"

private class HelpSection(val title: String, val paragraphs: List<String>)

private val help = listOf(
    HelpSection(
        "¿Qué es PingScout?",
        listOf(
            "PingScout encuentra los equipos conectados a tu red (cámaras, routers, impresoras, PLC, switches, PCs…) " +
                "aunque estén configurados en otra red. Por ejemplo: tu PC tiene 192.168.1.20 y la cámara viene de " +
                "fábrica con 192.168.0.64 o 172.16.10.50. Un escáner normal no la ve; PingScout sí.",
            "Además trae calculadora IPv4/IPv6, subredes, escáner de puertos, ping y otras herramientas en las pestañas de abajo.",
        ),
    ),
    HelpSection(
        "Antes de empezar (solo la primera vez)",
        listOf(
            "1. Instala Npcap: en la pestaña \"Buscar equipos\" pulsa \"Descargar Npcap\", baja el instalador y ejecútalo " +
                "dejando las opciones como vienen. Es gratis y lo usa también Wireshark.",
            "2. Si Windows pregunta por el Firewall, pulsa \"Permitir\".",
            "3. Conecta el equipo que buscas a la misma red que el PC: al mismo switch, al mismo router o directo " +
                "con un cable al PC. Si está detrás de otro router no se puede ver (el router lo separa).",
        ),
    ),
    HelpSection(
        "Buscar equipos paso a paso",
        listOf(
            "1. Abre la pestaña \"Buscar equipos\".",
            "2. En \"Tarjeta de red\" deja la que aparece (o elige la del cable si usas uno).",
            "3. Deja la búsqueda \"Rápida\" y pulsa el botón verde \"Buscar todos los equipos\".",
            "4. Espera. Los equipos van apareciendo solos. Los de otra red salen en otro color con la etiqueta \"OTRA SUBRED\".",
            "5. Cuando termine el barrido, la app sigue escuchando: si enciendes o reinicias un equipo en ese momento, " +
                "aparecerá también (los equipos \"se presentan\" al arrancar). Pulsa \"Detener\" cuando quieras.",
            "Si no aparece: prueba \"A fondo\", o activa \"Preguntar dos veces\" en Opciones avanzadas, " +
                "o desenchufa y vuelve a enchufar el equipo mientras la app escucha.",
        ),
    ),
    HelpSection(
        "Entender los resultados",
        listOf(
            "IP: la dirección del equipo. Si tiene varias, se muestran todas.",
            "ESTE EQUIPO (tu PC): el primero de la lista es tu propio PC, con su IP, nombre y tarjeta de red.",
            "MAC y fabricante: la \"matrícula\" de la tarjeta de red y quién la fabricó (Hikvision, TP-Link, Cisco…). " +
                "Te ayuda a saber qué aparato es.",
            "OTRA SUBRED: el equipo está en tu cable pero con una IP de otra red. Para entrar en él usa \"Conectarme a este equipo\".",
            "Su red probable / su puerta de enlace: la app ve a quién intenta hablar el equipo y deduce su configuración.",
            "TU PUERTA DE ENLACE: el router por el que tu PC sale a internet. \"Router\": otro equipo que reparte IPs (DHCP) o al que varios equipos usan como salida. Un móvil o PC normal nunca lleva esta etiqueta.",
            "Conflicto de IP: dos equipos con la misma IP. Causa cortes; cambia la IP de uno.",
            "Detectado por: cómo se descubrió (ARP, DHCP, mDNS, NetBIOS, LLDP, CDP…). Da igual cuál, todos son fiables.",
            "Botones de cada equipo: \"Copiar IP\" la copia al portapapeles; \"Abrir en navegador\" abre su página web de " +
                "configuración; \"Ver puertos\" muestra qué servicios tiene abiertos; \"Hacer ping\" envía 4 paquetes y te dice " +
                "si responde y cuánto tarda.",
        ),
    ),
    HelpSection(
        "Entrar a un equipo de otra subred",
        listOf(
            "Pulsa \"Conectarme a este equipo\". Windows pedirá permiso de administrador (pulsa Sí). La app añade a tu PC " +
                "una IP extra de la red de ese equipo (por ejemplo 192.168.0.250) sin quitarte la tuya.",
            "Sigues con internet: antes de tocar nada, PingScout guarda tu configuración. Si tu PC recibía la IP automáticamente " +
                "(DHCP), la deja fija con la misma IP, puerta de enlace y DNS mientras dure la conexión, porque Windows no permite " +
                "IPs extra con DHCP activo.",
            "Después pulsa \"Abrir en navegador\" para ver su página de configuración, o \"Ver puertos\" para saber qué servicios tiene.",
            "Al terminar pulsa \"Restaurar mi red\": quita la IP extra y vuelve a DHCP (automático) como estaba. " +
                "Si cierras PingScout sin hacerlo, lo hace sola al cerrar; y si el PC se apagó antes, te lo ofrece al volver a abrirla.",
            "Si algo falla y te quedas sin internet, arréglalo a mano: Configuración de Windows › Red e Internet › Ethernet " +
                "(o Wi-Fi) › Asignación de IP › Editar › Automático (DHCP).",
        ),
    ),
    HelpSection(
        "Tipos de búsqueda",
        listOf(
            "Rápida (unos 2 min): todas las 192.168.x.x, toda la 10.0.x.x y las direcciones típicas (.1, .254, .100, .64…) " +
                "de 10.x.x.x y 172.16-31.x.x. Encuentra casi todo.",
            "A fondo (unos 8 min): además recorre completa la red 172.16.0.0/12.",
            "Solo escuchar: no envía nada, solo apunta a los equipos que hablan solos. Útil en redes delicadas.",
            "Mis rangos: escribe tú las redes, por ejemplo 10.20.0.0/16, 192.168.50.1-192.168.50.100 o una IP suelta.",
            "En todos los casos, si aparece un equipo de una red nueva, la app revisa entera esa red para encontrar a sus vecinos.",
        ),
    ),
    HelpSection(
        "Hacer ping",
        listOf(
            "Pulsa \"Hacer ping\" en un equipo: se abre una ventana con las 4 respuestas en vivo. \"El equipo responde\" " +
                "significa que hay comunicación; el tiempo (ms) indica lo rápida que es.",
            "Si no responde y el equipo está en OTRA SUBRED, primero pulsa \"Conectarme a este equipo\" y repite el ping. " +
                "Algunos equipos (por ejemplo PCs con firewall) no responden al ping aunque estén encendidos.",
        ),
    ),
    HelpSection(
        "Fabricante de cada equipo",
        listOf(
            "Debajo de la IP aparece quién fabricó la tarjeta de red (Xiaomi, TP-Link, Hikvision, Espressif…), " +
                "sacado de la MAC con la base de datos de Wireshark incluida en el programa (no necesita internet).",
            "Espressif fabrica los chips de casi todos los enchufes y luces inteligentes (Sonoff, Tuya, Shelly…).",
            "\"MAC aleatoria\": los móviles y PCs modernos inventan una MAC por privacidad, así que no se puede saber la marca. " +
                "Suelen ser teléfonos.",
        ),
    ),
    HelpSection(
        "Avisos de equipos nuevos",
        listOf(
            "La primera vez que buscas, PingScout guarda todos los equipos encontrados como \"conocidos\".",
            "En las búsquedas siguientes, si aparece uno que nunca había visto, sale con la etiqueta NUEVO y Windows " +
                "muestra un aviso junto al reloj. Así detectas intrusos en tu Wi-Fi o aparatos que alguien conectó.",
            "Si el equipo es tuyo, pulsa \"Marcar todos como conocidos\". Puedes apagar los avisos con la casilla de la lista.",
            "Los móviles con MAC aleatoria pueden salir como nuevos de vez en cuando, porque cambian de MAC.",
        ),
    ),
    HelpSection(
        "Guardar la lista (Excel)",
        listOf(
            "\"Guardar lista (Excel)\" crea un archivo .csv con IP, MAC, fabricante, nombre, si es nuevo y cómo se detectó. " +
                "Ábrelo con doble clic en Excel o LibreOffice.",
        ),
    ),
    HelpSection(
        "Pestaña Internet",
        listOf(
            "Mi IP pública: la dirección con la que sales a internet, tu proveedor y la ubicación aproximada.",
            "Velocidad: mide latencia, descarga y subida (unos 20 segundos, con servidores de Cloudflare).",
            "Ping continuo: un ping por segundo con gráfico. La línea es el tiempo de respuesta; las barras rojas son paquetes " +
                "perdidos. Abajo te dice si la conexión es estable o tiene cortes. Prueba primero con \"Mi router\": si ahí ya " +
                "hay pérdidas, el problema está en tu Wi-Fi o cable; si solo falla hacia 8.8.8.8, está en tu proveedor.",
            "Traceroute: lista los routers por los que pasa tu conexión hasta un sitio y te dice en cuál deja de responder.",
            "Consulta DNS: escribe un dominio (google.com) para ver su IP, o una IP para ver su nombre.",
        ),
    ),
    HelpSection(
        "Analizar equipo (puertos, servicios y sistema)",
        listOf(
            "En cada equipo encontrado pulsa \"Analizar equipo\". PingScout revisa unos 75 puertos conocidos (web, SSH, " +
                "carpetas compartidas, impresión, cámaras, escritorio remoto, Modbus, Siemens S7, MQTT…) y, en los abiertos, " +
                "lee el saludo del servicio (marca del servidor web, título de la página, versión de SSH…).",
            "Con eso deduce el tipo de equipo (impresora, cámara IP, PLC, NAS, PC con Windows, router, Chromecast, iPhone, " +
                "enchufe inteligente…) y el sistema operativo probable, usando además el fabricante y el TTL del ping " +
                "(64 suele ser Linux/Android/iPhone, 128 Windows, 255 equipos de red).",
            "El resultado queda en la tarjeta como \"Tipo probable\". Los puertos web tienen un botón \"Abrir\".",
            "Es una estimación, como nmap: un firewall puede ocultar puertos. Solo se conecta a los puertos, no cambia nada en el equipo. " +
                "Si el equipo está en otra subred, primero usa \"Conectarme a este equipo\".",
        ),
    ),
    HelpSection(
        "Puerto serie (RS-232)",
        listOf(
            "1. Conecta el adaptador USB-serie o el equipo: aparece en la lista como COM3, COM4… con su chip (CH340, FTDI, " +
                "Prolific, CP210x, Arduino…). El que se acaba de enchufar se marca como RECIÉN CONECTADO. " +
                "Si no aparece, falta el controlador del chip: Windows lo muestra en el Administrador de dispositivos.",
            "2. Elige velocidad, bits de datos, paridad, bits de parada y control de flujo (o un atajo como 9600 8N1) y pulsa Conectar.",
            "3. Terminal: lo recibido aparece en verde (←) y lo enviado en azul (→), con la hora. Puedes verlo como texto o en HEX, " +
                "enviar texto con CR/LF al final o bytes en HEX (ej.: 01 03 00 00 00 0A C5 CD), limpiar y guardar el registro.",
            "Señales: los puntos CTS, DSR, DCD y RI se encienden cuando el equipo las activa; DTR y RTS se pueden activar o apagar. " +
                "\"Enviar BREAK\" despierta algunos equipos.",
            "Detectar velocidad: escucha en cada velocidad y elige la que da texto legible. El equipo debe estar enviando datos " +
                "(enciéndelo o reinícialo durante la prueba).",
            "Prueba de lazo: une los pines 2 y 3 del conector DB9 y pulsa Probar; si vuelve todo igual, el adaptador y el cable están bien. " +
                "Uniendo 7-8 y 4-6 también se prueban RTS/CTS y DTR/DSR.",
            "Modbus RTU: lee registros (función 03 o 04) de PLC, variadores y medidores, y \"Buscar esclavos\" encuentra qué " +
                "números de esclavo responden. Si no responde nadie, revisa velocidad, paridad y, en RS-485, los cables A y B (prueba invertirlos).",
            "Cable: entre dos equipos tipo PC/DTE se usa cable cruzado (null-modem: 2↔3). Si no llega nada, prueba cruzar TX y RX.",
        ),
    ),
    HelpSection(
        "Temas de color",
        listOf(
            "Pulsa el icono de la paleta (junto al logo, en Buscar o en Ayuda) y elige entre Claro, Oscuro, Esmeralda o Medianoche. " +
                "PingScout recuerda tu elección para la próxima vez.",
        ),
    ),
    HelpSection(
        "Problemas frecuentes",
        listOf(
            "\"Falta instalar Npcap\": instálalo y pulsa \"Ya lo instalé\". Si sigue igual, reinicia el PC.",
            "\"Sin permiso para usar la tarjeta\": Npcap se instaló solo para administradores. Abre PingScout con clic derecho › " +
                "Ejecutar como administrador, o reinstala Npcap sin marcar \"Restrict Npcap driver's access to Administrators only\".",
            "No aparece nada en Wi-Fi: algunos routers Wi-Fi aíslan a los clientes. Usa cable si puedes y baja la velocidad a 1000.",
            "Aparece un equipo con muchísimas IPs: es un router que contesta por otros (proxy ARP). Es normal.",
            "Puerto serie \"No se pudo abrir COMx\": otro programa lo tiene abierto (Arduino IDE, PuTTY, Cura…). Ciérralo y vuelve a intentar.",
            "La búsqueda genera tráfico de difusión en la red. En redes de producción sensibles usa \"Solo escuchar\" o pide permiso al responsable.",
        ),
    ),
)

@Composable
fun HelpScreen() {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SectionCard {
                val theme = LocalAppTheme.current
                Image(
                    hqPainter(if (theme.isDark) "logo_dark.png" else "logo_light.png"),
                    contentDescription = "PingScout",
                    modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp),
                    contentScale = ContentScale.Fit,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("by", style = MaterialTheme.typography.bodyMedium)
                    Image(
                        hqPainter("southdevs.jpg"),
                        contentDescription = "SouthDevs",
                        modifier = Modifier.height(44.dp).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Fit,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$APP_NAME · versión $APP_VERSION", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    ThemePicker()
                }
                Text(
                    "Npcap: " + (Pcap.version() ?: "no instalado"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openInBrowser(Pcap.NPCAP_URL) }) { Text("Descargar Npcap") }
                }
            }
        }
        help.forEach { s ->
            item {
                SectionCard(s.title) {
                    s.paragraphs.forEach { p ->
                        Text(
                            p,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (p.endsWith(":")) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}
