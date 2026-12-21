plugins {
    id("org.jetbrains.kotlin.jvm") version "2.3.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21"
    application
}

group = "de.hko.kochbuch"
version = System.getenv("VERSION_NAME") ?: "dev"


application {
    mainClass.set("de.hko.kochbuch.server.MainKt")
}

val ktor = "3.6.3"

dependencies {
    implementation(project(":core"))

    implementation("io.ktor:ktor-server-core:$ktor")
    implementation("io.ktor:ktor-server-netty:$ktor")
    implementation("io.ktor:ktor-server-content-negotiation:$ktor")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktor")
    implementation("io.ktor:ktor-server-status-pages:$ktor")
    implementation("io.ktor:ktor-server-call-logging:$ktor")
    implementation("io.ktor:ktor-server-sse:$ktor")
    implementation("io.ktor:ktor-server-compression:$ktor")
    implementation("io.ktor:ktor-server-default-headers:$ktor")
    implementation("io.ktor:ktor-server-forwarded-header:$ktor")

    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    implementation("ch.qos.logback:logback-classic:1.5.38")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.24.1")
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")

    testImplementation("io.ktor:ktor-server-test-host:$ktor")
    testImplementation("io.ktor:ktor-client-content-negotiation:$ktor")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.3.21")
    testImplementation("junit:junit:4.13.2")
    // MQTT-Broker für den Home-Assistant-Test
    testImplementation("io.moquette:moquette-broker:0.17")
}

// Fertige Weboberfläche (web/dist) wird ins Server-Jar gepackt, wenn vorhanden
val webDist = file("../web/dist")
tasks.processResources {
    if (webDist.exists()) {
        from(webDist) { into("web") }
    }
}

tasks.test {
    useJUnit()
}

// Versionsnummer für die Anzeige in den Einstellungen
tasks.jar {
    manifest { attributes("Implementation-Version" to project.version) }
}
