package com.aese.ipcalc.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.aese.ipcalc.core.t
import com.aese.ipcalc.desktop.l2.Pcap
import com.aese.ipcalc.ui.SectionCard

const val APP_NAME = "PingScout by SouthDevs"
const val APP_VERSION = "1.4.0"
const val CONTACT_EMAIL = "southdevs@proton.me"

private class HelpSection(val title: String, val paragraphs: List<String>)

/** Se arma cada vez para que salga en el idioma elegido. */
private fun help(): List<HelpSection> = listOf(
    HelpSection(
        t("¿Qué es PingScout?", "What is PingScout?"),
        listOf(
            t(
                "PingScout encuentra los equipos conectados a tu red (cámaras, routers, impresoras, PLC, switches, PCs…) " +
                    "aunque estén configurados en otra red. Por ejemplo: tu PC tiene 192.168.1.20 y la cámara viene de " +
                    "fábrica con 192.168.0.64 o 172.16.10.50. Un escáner normal no la ve; PingScout sí.",
                "PingScout finds the devices connected to your network (cameras, routers, printers, PLCs, switches, PCs…) " +
                    "even when they are configured for another network. For example: your PC has 192.168.1.20 and the camera ships " +
                    "with 192.168.0.64 or 172.16.10.50. A normal scanner cannot see it; PingScout can.",
            ),
            t(
                "Además trae calculadora IPv4/IPv6, subredes, escáner de puertos, ping, pruebas de internet, las conexiones del PC " +
                    "(como TCPView) y herramientas para puerto serie RS-232, en las pestañas de abajo.",
                "It also includes an IPv4/IPv6 calculator, subnets, port scanner, ping, internet tests, the PC's connections " +
                    "(like TCPView) and RS-232 serial port tools, in the tabs at the bottom.",
            ),
        ),
    ),
    HelpSection(
        t("Antes de empezar (solo la primera vez)", "Before you start (first time only)"),
        listOf(
            t(
                "1. Instala Npcap: en la pestaña \"Buscar\" pulsa \"Descargar Npcap\", baja el instalador y ejecútalo " +
                    "dejando las opciones como vienen. Es gratis y lo usa también Wireshark.",
                "1. Install Npcap: in the \"Find\" tab press \"Download Npcap\", get the installer and run it " +
                    "with the default options. It is free and Wireshark uses it too.",
            ),
            t("2. Si Windows pregunta por el Firewall, pulsa \"Permitir\".", "2. If Windows asks about the Firewall, press \"Allow\"."),
            t(
                "3. Conecta el equipo que buscas a la misma red que el PC: al mismo switch, al mismo router o directo " +
                    "con un cable al PC. Si está detrás de otro router no se puede ver (el router lo separa).",
                "3. Connect the device you are looking for to the same network as the PC: the same switch, the same router or " +
                    "directly with a cable to the PC. If it is behind another router it cannot be seen (the router separates it).",
            ),
        ),
    ),
    HelpSection(
        t("Buscar equipos paso a paso", "Finding devices step by step"),
        listOf(
            t("1. Abre la pestaña \"Buscar\".", "1. Open the \"Find\" tab."),
            t(
                "2. En \"Tarjeta de red\" deja la que aparece (o elige la del cable si usas uno).",
                "2. In \"Network adapter\" keep the one shown (or choose the wired one if you use a cable).",
            ),
            t(
                "3. Deja la búsqueda \"Rápida\" y pulsa el botón verde \"Buscar todos los equipos\".",
                "3. Keep the \"Quick\" search and press the green \"Find all devices\" button.",
            ),
            t(
                "4. Espera. Los equipos van apareciendo solos. Los de otra red salen en otro color con la etiqueta \"OTRA SUBRED\".",
                "4. Wait. Devices appear by themselves. The ones from another network show in another color with the \"OTHER SUBNET\" label.",
            ),
            t(
                "5. Cuando termina el barrido, la app sigue escuchando: si enciendes o reinicias un equipo en ese momento, " +
                    "aparecerá también (los equipos \"se presentan\" al arrancar). La escucha termina sola después del tiempo " +
                    "elegido en \"Al final, escuchar durante\" (5 minutos de fábrica), o cuando pulsas \"Detener\".",
                "5. When the sweep ends, the app keeps listening: if you power on or restart a device then, " +
                    "it will appear too (devices \"introduce themselves\" when they boot). Listening stops by itself after the time " +
                    "chosen in \"At the end, keep listening for\" (5 minutes by default), or when you press \"Stop\".",
            ),
            t(
                "Si no aparece: prueba \"A fondo\", o activa \"Preguntar dos veces\" en Opciones avanzadas, " +
                    "o desenchufa y vuelve a enchufar el equipo mientras la app escucha.",
                "If it does not appear: try \"Thorough\", or turn on \"Ask twice\" in Advanced options, " +
                    "or unplug and plug the device back in while the app is listening.",
            ),
        ),
    ),
    HelpSection(
        t("Entender los resultados", "Understanding the results"),
        listOf(
            t("IP: la dirección del equipo. Si tiene varias, se muestran todas.", "IP: the device's address. If it has several, all are shown."),
            t(
                "ESTE EQUIPO (tu PC): el primero de la lista es tu propio PC, con su IP, nombre y tarjeta de red.",
                "THIS PC (yours): the first one in the list is your own PC, with its IP, name and network adapter.",
            ),
            t(
                "MAC y fabricante: la \"matrícula\" de la tarjeta de red y quién la fabricó (Hikvision, TP-Link, Cisco…). " +
                    "Te ayuda a saber qué aparato es.",
                "MAC and vendor: the network card's \"license plate\" and who made it (Hikvision, TP-Link, Cisco…). " +
                    "It helps you know which device it is.",
            ),
            t(
                "OTRA SUBRED: el equipo está en tu cable pero con una IP de otra red. Para entrar en él usa \"Conectarme a este equipo\".",
                "OTHER SUBNET: the device is on your cable but with an IP from another network. To reach it use \"Connect me to this device\".",
            ),
            t(
                "Su red probable / su puerta de enlace: la app ve a quién intenta hablar el equipo y deduce su configuración.",
                "Its probable network / its gateway: the app sees who the device tries to talk to and works out its settings.",
            ),
            t(
                "TU PUERTA DE ENLACE: el router por el que tu PC sale a internet. \"Router\": otro equipo que reparte IPs (DHCP) " +
                    "o al que varios equipos usan como salida. Un móvil o PC normal nunca lleva esta etiqueta.",
                "YOUR GATEWAY: the router your PC uses to reach the internet. \"Router\": another device that hands out IPs (DHCP) " +
                    "or that several devices use as their exit. A normal phone or PC never gets this label.",
            ),
            t("Conflicto de IP: dos equipos con la misma IP. Causa cortes; cambia la IP de uno.", "IP conflict: two devices with the same IP. It causes drops; change the IP of one."),
            t(
                "Detectado por: cómo se descubrió (ARP, DHCP, mDNS, NetBIOS, LLDP, CDP…). Da igual cuál, todos son fiables.",
                "Detected by: how it was discovered (ARP, DHCP, mDNS, NetBIOS, LLDP, CDP…). Any of them is reliable.",
            ),
            t(
                "Botones de cada equipo: \"Copiar IP\" la copia al portapapeles; \"Abrir en navegador\" abre su página web de " +
                    "configuración; \"Ver puertos\" muestra qué servicios tiene abiertos; \"Hacer ping\" envía 4 paquetes; " +
                    "\"Analizar equipo\" averigua qué tipo de aparato es; \"Ponerle nombre\" le da un nombre tuyo.",
                "Buttons on each device: \"Copy IP\" copies it to the clipboard; \"Open in browser\" opens its configuration " +
                    "web page; \"View ports\" shows which services are open; \"Ping\" sends 4 packets; " +
                    "\"Analyze device\" works out what kind of device it is; \"Give it a name\" lets you name it.",
            ),
        ),
    ),
    HelpSection(
        t("Ponerle nombre a un equipo", "Naming a device"),
        listOf(
            t(
                "Pulsa \"Ponerle nombre\" y escribe, por ejemplo, \"Impresora oficina\" o \"Cámara portón\". El nombre aparece grande " +
                    "arriba de la tarjeta, sirve para el filtro y se guarda en el Excel.",
                "Press \"Give it a name\" and type, for example, \"Office printer\" or \"Gate camera\". The name shows in large text " +
                    "at the top of the card, works in the filter and is saved in the Excel file.",
            ),
            t(
                "Se recuerda por la MAC, así que sigue aunque el equipo cambie de IP. Para quitarlo, déjalo vacío.",
                "It is remembered by the MAC, so it stays even if the device changes IP. To remove it, leave it empty.",
            ),
        ),
    ),
    HelpSection(
        t("Entrar a un equipo de otra subred", "Reaching a device on another subnet"),
        listOf(
            t(
                "Pulsa \"Conectarme a este equipo\". Windows pedirá permiso de administrador (pulsa Sí). La app añade a tu PC " +
                    "una IP extra de la red de ese equipo (por ejemplo 192.168.0.250) sin quitarte la tuya.",
                "Press \"Connect me to this device\". Windows will ask for administrator permission (press Yes). The app adds to your PC " +
                    "an extra IP from that device's network (for example 192.168.0.250) without removing yours.",
            ),
            t(
                "Sigues con internet: antes de tocar nada, PingScout guarda tu configuración. Si tu PC recibía la IP automáticamente " +
                    "(DHCP), la deja fija con la misma IP, puerta de enlace y DNS mientras dure la conexión, porque Windows no permite " +
                    "IPs extra con DHCP activo.",
                "You keep your internet: before changing anything, PingScout saves your settings. If your PC got its IP automatically " +
                    "(DHCP), it fixes the same IP, gateway and DNS while the connection lasts, because Windows does not allow " +
                    "extra IPs with DHCP on.",
            ),
            t(
                "Después pulsa \"Abrir en navegador\" para ver su página de configuración, o \"Analizar equipo\" para saber qué servicios tiene.",
                "Then press \"Open in browser\" to see its configuration page, or \"Analyze device\" to find out which services it has.",
            ),
            t(
                "Al terminar pulsa \"Restaurar mi red\": quita la IP extra y vuelve a DHCP (automático) como estaba. " +
                    "Si cierras PingScout sin hacerlo, lo hace sola al cerrar; y si el PC se apagó antes, te lo ofrece al volver a abrirla.",
                "When you finish press \"Restore my network\": it removes the extra IP and goes back to DHCP (automatic) as before. " +
                    "If you close PingScout without doing it, it does it by itself on exit; and if the PC shut down first, it offers it next time.",
            ),
            t(
                "Si algo falla y te quedas sin internet, arréglalo a mano: Configuración de Windows › Red e Internet › Ethernet " +
                    "(o Wi-Fi) › Asignación de IP › Editar › Automático (DHCP).",
                "If something fails and you lose internet, fix it by hand: Windows Settings › Network & Internet › Ethernet " +
                    "(or Wi-Fi) › IP assignment › Edit › Automatic (DHCP).",
            ),
        ),
    ),
    HelpSection(
        t("Tipos de búsqueda", "Search types"),
        listOf(
            t(
                "Rápida (unos 2 min): todas las 192.168.x.x, toda la 10.0.x.x y las direcciones típicas (.1, .254, .100, .64…) " +
                    "de 10.x.x.x y 172.16-31.x.x. Encuentra casi todo.",
                "Quick (about 2 min): all of 192.168.x.x, all of 10.0.x.x and the typical addresses (.1, .254, .100, .64…) " +
                    "of 10.x.x.x and 172.16-31.x.x. Finds almost everything.",
            ),
            t("A fondo (unos 8 min): además recorre completa la red 172.16.0.0/12.", "Thorough (about 8 min): also sweeps the whole 172.16.0.0/12 network."),
            t(
                "Solo escuchar: no envía nada, solo apunta a los equipos que hablan solos. Útil en redes delicadas.",
                "Listen only: sends nothing, it only records the devices that talk by themselves. Useful on sensitive networks.",
            ),
            t(
                "Mis rangos: escribe tú las redes, por ejemplo 10.20.0.0/16, 192.168.50.1-192.168.50.100 o una IP suelta.",
                "My ranges: type the networks yourself, for example 10.20.0.0/16, 192.168.50.1-192.168.50.100 or a single IP.",
            ),
            t(
                "En todos los casos, si aparece un equipo de una red nueva, la app revisa entera esa red para encontrar a sus vecinos.",
                "In every case, if a device from a new network shows up, the app checks that whole network to find its neighbors.",
            ),
        ),
    ),
    HelpSection(
        t("Hacer ping", "Ping"),
        listOf(
            t(
                "Pulsa \"Hacer ping\" en un equipo: se abre una ventana con las 4 respuestas en vivo. \"El equipo responde\" " +
                    "significa que hay comunicación; el tiempo (ms) indica lo rápida que es.",
                "Press \"Ping\" on a device: a window opens with the 4 replies live. \"The device responds\" " +
                    "means there is communication; the time (ms) shows how fast it is.",
            ),
            t(
                "Si no responde y el equipo está en OTRA SUBRED, primero pulsa \"Conectarme a este equipo\" y repite el ping. " +
                    "Algunos equipos (por ejemplo PCs con firewall) no responden al ping aunque estén encendidos.",
                "If it does not respond and the device is on ANOTHER SUBNET, first press \"Connect me to this device\" and ping again. " +
                    "Some devices (for example PCs with a firewall) do not answer ping even when they are on.",
            ),
        ),
    ),
    HelpSection(
        t("Analizar equipo (puertos, servicios y sistema)", "Analyze device (ports, services and system)"),
        listOf(
            t(
                "En cada equipo pulsa \"Analizar equipo\". PingScout revisa unos 75 puertos conocidos (web, SSH, carpetas " +
                    "compartidas, impresión, cámaras, escritorio remoto, Modbus, Siemens S7, MQTT…) y, en los abiertos, lee el " +
                    "saludo del servicio (marca del servidor web, título de la página, versión de SSH…). En los puertos seguros " +
                    "(443, 8443…) lee además el certificado, que muchas veces trae la marca y el modelo.",
                "On each device press \"Analyze device\". PingScout checks about 75 well-known ports (web, SSH, shared folders, " +
                    "printing, cameras, remote desktop, Modbus, Siemens S7, MQTT…) and, on the open ones, reads the service " +
                    "greeting (web server brand, page title, SSH version…). On secure ports (443, 8443…) it also reads the " +
                    "certificate, which often includes the brand and model.",
            ),
            t(
                "Con eso deduce el tipo de equipo (impresora, cámara IP, PLC, NAS, PC con Windows, router, Chromecast, iPhone, " +
                    "enchufe inteligente…) y el sistema operativo probable, usando además el fabricante y el TTL del ping " +
                    "(64 suele ser Linux/Android/iPhone, 128 Windows, 255 equipos de red).",
                "From that it works out the device type (printer, IP camera, PLC, NAS, Windows PC, router, Chromecast, iPhone, " +
                    "smart plug…) and the probable operating system, also using the vendor and the ping TTL " +
                    "(64 is usually Linux/Android/iPhone, 128 Windows, 255 network gear).",
            ),
            t(
                "\"Analizar todos\" (arriba de la lista) analiza todos los equipos que se ven, de a tres a la vez. El resultado queda " +
                    "en cada tarjeta como \"Tipo probable\" y también sale en el Excel.",
                "\"Analyze all\" (above the list) analyzes every device shown, three at a time. The result stays " +
                    "on each card as \"Probable type\" and is also included in the Excel file.",
            ),
            t(
                "Es una estimación, como nmap: un firewall puede ocultar puertos. Solo se conecta a los puertos, no cambia nada en el equipo. " +
                    "Si el equipo está en otra subred, primero usa \"Conectarme a este equipo\".",
                "It is an estimate, like nmap: a firewall can hide ports. It only connects to the ports and changes nothing on the device. " +
                    "If the device is on another subnet, first use \"Connect me to this device\".",
            ),
        ),
    ),
    HelpSection(
        t("Fabricante de cada equipo", "Vendor of each device"),
        listOf(
            t(
                "Debajo de la IP aparece quién fabricó la tarjeta de red (Xiaomi, TP-Link, Hikvision, Espressif…), " +
                    "sacado de la MAC con la base de datos de Wireshark incluida en el programa (no necesita internet).",
                "Below the IP you see who made the network card (Xiaomi, TP-Link, Hikvision, Espressif…), " +
                    "taken from the MAC with the Wireshark database included in the program (no internet needed).",
            ),
            t(
                "Espressif fabrica los chips de casi todos los enchufes y luces inteligentes (Sonoff, Tuya, Shelly…).",
                "Espressif makes the chips in almost every smart plug and light (Sonoff, Tuya, Shelly…).",
            ),
            t(
                "\"MAC aleatoria\": los móviles y PCs modernos inventan una MAC por privacidad, así que no se puede saber la marca. " +
                    "Suelen ser teléfonos.",
                "\"Random MAC\": modern phones and PCs make up a MAC for privacy, so the brand cannot be known. " +
                    "They are usually phones.",
            ),
        ),
    ),
    HelpSection(
        t("Avisos de equipos nuevos", "New device alerts"),
        listOf(
            t(
                "La primera vez que buscas, PingScout guarda todos los equipos encontrados como \"conocidos\".",
                "The first time you search, PingScout saves every device found as \"known\".",
            ),
            t(
                "En las búsquedas siguientes, si aparece uno que nunca había visto, sale con la etiqueta NUEVO y Windows " +
                    "muestra un aviso junto al reloj. Así detectas intrusos en tu Wi-Fi o aparatos que alguien conectó.",
                "In later searches, if one shows up that it has never seen, it gets the NEW label and Windows " +
                    "shows a notification next to the clock. That way you spot intruders on your Wi-Fi or devices someone plugged in.",
            ),
            t(
                "Si el equipo es tuyo, pulsa \"Marcar todos como conocidos\". Puedes apagar los avisos con la casilla de la lista.",
                "If the device is yours, press \"Mark all as known\". You can turn the alerts off with the checkbox above the list.",
            ),
            t(
                "Los móviles con MAC aleatoria pueden salir como nuevos de vez en cuando, porque cambian de MAC.",
                "Phones with a random MAC may show up as new from time to time, because they change their MAC.",
            ),
        ),
    ),
    HelpSection(
        t("Guardar la lista (Excel)", "Saving the list (Excel)"),
        listOf(
            t(
                "\"Guardar lista (Excel)\" crea un archivo .csv con IP, tu nombre para el equipo, MAC, fabricante, tipo y sistema " +
                    "probable, puertos abiertos, si es nuevo y cómo se detectó. Ábrelo con doble clic en Excel o LibreOffice.",
                "\"Save list (Excel)\" creates a .csv file with IP, your name for the device, MAC, vendor, probable type and system, " +
                    "open ports, whether it is new and how it was detected. Open it with a double click in Excel or LibreOffice.",
            ),
        ),
    ),
    HelpSection(
        t("Pestaña Internet", "Internet tab"),
        listOf(
            t(
                "Mi IP pública: la dirección con la que sales a internet, tu proveedor y la ubicación aproximada.",
                "My public IP: the address you use on the internet, your provider and the approximate location.",
            ),
            t(
                "Velocidad: mide latencia, descarga y subida (unos 20 segundos, con servidores de Cloudflare).",
                "Speed: measures latency, download and upload (about 20 seconds, with Cloudflare servers).",
            ),
            t(
                "Ping continuo: un ping por segundo con gráfico. La línea es el tiempo de respuesta; las barras rojas son paquetes " +
                    "perdidos. Abajo te dice si la conexión es estable o tiene cortes. Prueba primero con \"Mi router\": si ahí ya " +
                    "hay pérdidas, el problema está en tu Wi-Fi o cable; si solo falla hacia 8.8.8.8, está en tu proveedor.",
                "Continuous ping: one ping per second with a chart. The line is the response time; red bars are lost packets. " +
                    "Below it tells you whether the connection is stable or dropping. Try \"My router\" first: if there are losses " +
                    "there, the problem is your Wi-Fi or cable; if it only fails towards 8.8.8.8, it is your provider.",
            ),
            t(
                "Traceroute: lista los routers por los que pasa tu conexión hasta un sitio y te dice en cuál deja de responder.",
                "Traceroute: lists the routers your connection goes through to reach a site and tells you where it stops responding.",
            ),
            t(
                "Consulta DNS: escribe un dominio (google.com) para ver su IP, o una IP para ver su nombre.",
                "DNS lookup: type a domain (google.com) to see its IP, or an IP to see its name.",
            ),
        ),
    ),
    HelpSection(
        t("Pestaña Conexiones (como TCPView)", "Connections tab (like TCPView)"),
        listOf(
            t(
                "Muestra todas las conexiones de red de este PC: qué programa las usa (con su icono y PID), la IP y el puerto local, " +
                    "la IP y el puerto remoto con su nombre, y el estado. Se actualiza cada segundo: en verde las que se acaban " +
                    "de abrir y en rojo las que se cerraron. \"Pausar\" congela la lista para mirarla con calma.",
                "Shows every network connection on this PC: which program uses it (with its icon and PID), the local IP and port, " +
                    "the remote IP and port with its name, and the state. Refreshes every second: new ones in green and closed " +
                    "ones in red. \"Pause\" freezes the list so you can look at it calmly.",
            ),
            t(
                "Filtros: \"Establecidas\" (conexiones activas), \"Escuchando\" (programas que esperan conexiones, como servidores), " +
                    "\"Hacia internet\" (solo IPs públicas) y la búsqueda por programa, IP, puerto o estado.",
                "Filters: \"Established\" (active connections), \"Listening\" (programs waiting for connections, like servers), " +
                    "\"To the internet\" (public IPs only) and the search by program, IP, port or state.",
            ),
            t(
                "Pulsa una fila (o los tres puntos) para ver las acciones: copiar la IP, analizar el equipo remoto, " +
                    "\"¿De quién es esta IP?\" (consulta país y empresa en ipinfo.io solo cuando lo pulsas), abrir la ubicación " +
                    "del programa, \"Cerrar conexión\" y \"Terminar programa\".",
                "Click a row (or the three dots) to see the actions: copy the IP, analyze the remote device, " +
                    "\"Who owns this IP?\" (looks up country and company on ipinfo.io only when you press it), open the program's " +
                    "location, \"Close connection\" and \"End process\".",
            ),
            t(
                "Cerrar conexión y Terminar programa piden confirmación y permiso de administrador. Ojo: terminar un programa " +
                    "pierde lo que no haya guardado, y terminar uno del sistema puede dejar Windows inestable.",
                "Close connection and End process ask for confirmation and administrator permission. Careful: ending a program " +
                    "loses whatever it had not saved, and ending a system program can make Windows unstable.",
            ),
            t("\"Guardar (Excel)\" exporta la lista que estás viendo.", "\"Save (Excel)\" exports the list you are looking at."),
        ),
    ),
    HelpSection(
        t("Puerto serie (RS-232)", "Serial port (RS-232)"),
        listOf(
            t(
                "1. Conecta el adaptador USB-serie o el equipo: aparece en la lista como COM3, COM4… con su chip (CH340, FTDI, " +
                    "Prolific, CP210x, Arduino…). El que se acaba de enchufar se marca como RECIÉN CONECTADO. " +
                    "Si no aparece, falta el controlador del chip: Windows lo muestra en el Administrador de dispositivos.",
                "1. Plug in the USB-serial adapter or the device: it shows in the list as COM3, COM4… with its chip (CH340, FTDI, " +
                    "Prolific, CP210x, Arduino…). The one you just plugged in is marked JUST PLUGGED IN. " +
                    "If it does not appear, the chip's driver is missing: Windows shows it in Device Manager.",
            ),
            t(
                "2. Elige velocidad, bits de datos, paridad, bits de parada y control de flujo (o un atajo como 9600 8N1) y pulsa Conectar.",
                "2. Choose speed, data bits, parity, stop bits and flow control (or a shortcut like 9600 8N1) and press Connect.",
            ),
            t(
                "3. Terminal: lo recibido aparece en verde (←) y lo enviado en azul (→), con la hora. Puedes verlo como texto o en HEX, " +
                    "enviar texto con CR/LF al final o bytes en HEX (ej.: 01 03 00 00 00 0A C5 CD), limpiar y guardar el registro.",
                "3. Terminal: received data shows in green (←) and sent data in blue (→), with the time. You can view it as text or HEX, " +
                    "send text with CR/LF at the end or HEX bytes (e.g. 01 03 00 00 00 0A C5 CD), clear and save the log.",
            ),
            t(
                "Señales: los puntos CTS, DSR, DCD y RI se encienden cuando el equipo las activa; DTR y RTS se pueden activar o apagar. " +
                    "\"Enviar BREAK\" despierta algunos equipos.",
                "Signals: the CTS, DSR, DCD and RI dots light up when the device raises them; DTR and RTS can be turned on or off. " +
                    "\"Send BREAK\" wakes up some devices.",
            ),
            t(
                "Detectar velocidad: escucha en cada velocidad y elige la que da texto legible. El equipo debe estar enviando datos " +
                    "(enciéndelo o reinícialo durante la prueba).",
                "Detect speed: listens at each speed and picks the one that gives readable text. The device must be sending data " +
                    "(power it on or restart it during the test).",
            ),
            t(
                "Prueba de lazo: une los pines 2 y 3 del conector DB9 y pulsa Probar; si vuelve todo igual, el adaptador y el cable están bien. " +
                    "Uniendo 7-8 y 4-6 también se prueban RTS/CTS y DTR/DSR.",
                "Loopback test: join pins 2 and 3 of the DB9 connector and press Test; if everything comes back the same, the adapter and cable are fine. " +
                    "Joining 7-8 and 4-6 also tests RTS/CTS and DTR/DSR.",
            ),
            t(
                "Modbus RTU: lee registros (función 03 o 04) de PLC, variadores y medidores, y \"Buscar esclavos\" encuentra qué " +
                    "números de esclavo responden. Si no responde nadie, revisa velocidad, paridad y, en RS-485, los cables A y B (prueba invertirlos).",
                "Modbus RTU: reads registers (function 03 or 04) from PLCs, drives and meters, and \"Find slaves\" finds which " +
                    "slave numbers answer. If nobody answers, check speed, parity and, on RS-485, the A and B wires (try swapping them).",
            ),
            t(
                "Cable: entre dos equipos tipo PC/DTE se usa cable cruzado (null-modem: 2↔3). Si no llega nada, prueba cruzar TX y RX.",
                "Cable: between two PC/DTE-type devices use a crossed cable (null-modem: 2↔3). If nothing arrives, try crossing TX and RX.",
            ),
        ),
    ),
    HelpSection(
        t("Idioma y temas de color", "Language and color themes"),
        listOf(
            t(
                "El botón ES / EN (junto al logo, en Buscar o en Ayuda) cambia el idioma entre español e inglés. La primera vez " +
                    "PingScout usa el idioma de Windows.",
                "The ES / EN button (next to the logo, in Find or Help) switches the language between Spanish and English. The first time " +
                    "PingScout uses the Windows language.",
            ),
            t(
                "El icono de la paleta, a su lado, elige entre Claro, Oscuro, Esmeralda o Medianoche. PingScout recuerda tu elección, " +
                    "igual que el tamaño y la posición de la ventana.",
                "The palette icon next to it chooses between Light, Dark, Emerald or Midnight. PingScout remembers your choice, " +
                    "as well as the window's size and position.",
            ),
        ),
    ),
    HelpSection(
        t("Problemas frecuentes", "Common problems"),
        listOf(
            t(
                "\"Falta instalar Npcap\": instálalo y pulsa \"Ya lo instalé\". Si sigue igual, reinicia el PC.",
                "\"Npcap must be installed\": install it and press \"I installed it\". If nothing changes, restart the PC.",
            ),
            t(
                "\"Sin permiso para usar la tarjeta\": Npcap se instaló solo para administradores. Abre PingScout con clic derecho › " +
                    "Ejecutar como administrador, o reinstala Npcap sin marcar \"Restrict Npcap driver's access to Administrators only\".",
                "\"No permission to use the adapter\": Npcap was installed for administrators only. Open PingScout with right click › " +
                    "Run as administrator, or reinstall Npcap without ticking \"Restrict Npcap driver's access to Administrators only\".",
            ),
            t(
                "No aparece nada en Wi-Fi: algunos routers Wi-Fi aíslan a los clientes. Usa cable si puedes y baja la velocidad a 1000.",
                "Nothing appears on Wi-Fi: some Wi-Fi routers isolate clients. Use a cable if you can and lower the speed to 1000.",
            ),
            t(
                "Aparece un equipo con muchísimas IPs: es un router que contesta por otros (proxy ARP). Es normal.",
                "A device appears with lots of IPs: it is a router answering for others (proxy ARP). This is normal.",
            ),
            t(
                "Puerto serie \"No se pudo abrir COMx\": otro programa lo tiene abierto (Arduino IDE, PuTTY, Cura…). Ciérralo y vuelve a intentar.",
                "Serial port \"Could not open COMx\": another program has it open (Arduino IDE, PuTTY, Cura…). Close it and try again.",
            ),
            t(
                "La búsqueda genera tráfico de difusión en la red. En redes de producción sensibles usa \"Solo escuchar\" o pide permiso al responsable.",
                "The search generates broadcast traffic on the network. On sensitive production networks use \"Listen only\" or ask the person in charge.",
            ),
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
                    Text("$APP_NAME · " + t("versión", "version") + " $APP_VERSION", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    LanguagePicker()
                    ThemePicker()
                }
                Text(
                    "Npcap: " + (Pcap.version() ?: t("no instalado", "not installed")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openInBrowser(Pcap.NPCAP_URL) }) { Text(t("Descargar Npcap", "Download Npcap")) }
                }
            }
        }
        item {
            SectionCard(t("Contacto", "Contact")) {
                Text(
                    t("¿Dudas, sugerencias o encontraste un error? Escríbenos:", "Questions, suggestions or found a bug? Write to us:"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { openInBrowser("mailto:$CONTACT_EMAIL?subject=PingScout%20$APP_VERSION") }) {
                    Icon(Icons.Filled.Email, null)
                    Spacer(Modifier.width(8.dp))
                    Text(CONTACT_EMAIL, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        help().forEach { s ->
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
