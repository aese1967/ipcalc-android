import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    sourceSets["main"].kotlin.srcDir("../common/src")
    sourceSets["test"].kotlin.srcDir("../common/test")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    // Acceso a Npcap (wpcap.dll) para capturar y enviar tramas en capa 2
    implementation("net.java.dev.jna:jna:5.15.0")
    // Puertos serie (RS-232 / USB-serie) en Windows
    implementation("com.fazecast:jSerialComm:2.11.4")
    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "com.aese.ipcalc.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "PingScout by SouthDevs"
            packageVersion = "1.4.0"
            description = "PingScout - Network Scanner & Device Discovery"
            vendor = "SouthDevs"
            includeAllModules = true
            windows {
                iconFile.set(project.file("icons/icon.ico"))
                menu = true
                menuGroup = "SouthDevs"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "6b0f7a8e-3c1d-4f5a-9e2b-7d4c1a2b3c4d"
            }
            linux { iconFile.set(project.file("icons/icon.png")) }
        }
    }
}

// Capturas de pantalla con datos de ejemplo para la web: gradlew :desktop:screenshots
tasks.register<JavaExec>("screenshots") {
    group = "documentation"
    dependsOn("classes")
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.aese.ipcalc.desktop.Screenshots")
    args(rootProject.file("docs/screenshots").absolutePath)
}
