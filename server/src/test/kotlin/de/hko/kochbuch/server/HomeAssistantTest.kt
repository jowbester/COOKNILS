package de.hko.kochbuch.server

import de.hko.kochbuch.api.LoginRequest
import de.hko.kochbuch.api.LoginResponse
import de.hko.kochbuch.api.MqttSendResult
import de.hko.kochbuch.api.MqttSettings
import de.hko.kochbuch.api.NewUser
import de.hko.kochbuch.domain.Nutrition
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import io.moquette.broker.Server
import io.moquette.broker.config.MemoryConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeAssistantTest {
    private lateinit var dir: File
    private lateinit var app: KochbuchServer

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("kochbuch-ha").toFile()
        app = KochbuchServer(dir)
    }

    @AfterTest
    fun tearDown() {
        app.db.close()
        dir.deleteRecursively()
    }

    @Test
    fun brokerAddress() {
        assertEquals("tcp://192.168.178.20:1883", HomeAssistant.brokerUri("192.168.178.20"))
        assertEquals("tcp://192.168.178.20:1884", HomeAssistant.brokerUri(" 192.168.178.20:1884/ "))
        assertEquals("tcp://homeassistant.local:1883", HomeAssistant.brokerUri("mqtt://homeassistant.local"))
        assertEquals("ssl://ha.example.de:8883", HomeAssistant.brokerUri("mqtts://ha.example.de"))
        assertEquals("ssl://ha.example.de:9999", HomeAssistant.brokerUri("ssl://ha.example.de:9999"))
        assertFailsWith<BadRequest> { HomeAssistant.brokerUri("http://ha.local:8123") }
        assertFailsWith<BadRequest> { HomeAssistant.brokerUri("ha.local:8123/api") }
        assertFailsWith<BadRequest> { HomeAssistant.brokerUri("") }
    }

    @Test
    fun nextRunAt2330() {
        val zone = ZoneId.of("Europe/Berlin")
        fun at(h: Int, m: Int, day: Int = 21) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone)
        assertEquals(at(23, 30), HomeAssistant.nextRun(at(8, 0)))
        assertEquals(at(23, 30, 22), HomeAssistant.nextRun(at(23, 30)))
        assertEquals(at(23, 30, 22), HomeAssistant.nextRun(at(23, 45)))
        // Umstellung auf Sommerzeit
        val march = ZonedDateTime.of(2026, 3, 29, 1, 0, 0, 0, zone)
        assertEquals(ZonedDateTime.of(2026, 3, 29, 23, 30, 0, 0, zone), HomeAssistant.nextRun(march))
    }

    @Test
    fun settingsKeepPassword() {
        val ha = app.homeAssistant
        assertFailsWith<BadRequest> { ha.save(MqttSettings(enabled = true, server = "")) }
        var s = ha.save(MqttSettings(enabled = true, server = "192.168.178.20", username = "kochbuch", password = "pw"))
        assertTrue(s.enabled)
        assertTrue(s.hasPassword)
        assertEquals("", s.password)
        // Leeres Passwort lässt das gespeicherte stehen, "-" löscht es
        s = ha.save(s.copy(password = ""))
        assertTrue(s.hasPassword)
        s = ha.save(s.copy(password = "-"))
        assertFalse(s.hasPassword)
    }

    @Test
    fun sendsDailyTotalsWithDiscovery() {
        val port = ServerSocket(0).use { it.localPort }
        val broker = Server()
        broker.startServer(
            MemoryConfig(
                Properties().apply {
                    setProperty("host", "127.0.0.1")
                    setProperty("port", port.toString())
                    setProperty("websocket_port", "disabled")
                    setProperty("allow_anonymous", "true")
                    setProperty("persistence_enabled", "false")
                    setProperty("telemetry_enabled", "false")
                },
            ),
        )
        try {
            val nils = app.auth.createUser("Nils", "geheim123", admin = true)
            val anna = app.auth.createUser("Anna", "geheim123", admin = false)
            val day = LocalDate.of(2026, 12, 21)
            app.tracking.logQuick(nils.id, day.toEpochDay(), "Frühstück", Nutrition(500.4, 20.04, 60.06, 15.0))
            app.tracking.logQuick(nils.id, day.toEpochDay(), "Mittag", Nutrition(700.0, 40.0, 80.0, 20.0))
            // Anderer Tag zählt nicht mit
            app.tracking.logQuick(nils.id, day.toEpochDay() - 1, "Gestern", Nutrition(999.0, 1.0, 1.0, 1.0))

            app.homeAssistant.save(MqttSettings(enabled = true, server = "127.0.0.1:$port"))
            val result = app.homeAssistant.send(day)
            assertTrue(result.ok, result.message)
            assertTrue("Nils" in result.message && "Anna" in result.message)

            val retained = retainedMessages(port)
            val nilsState = Json.parseToJsonElement(retained.getValue(HomeAssistant.stateTopic(nils.id))).jsonObject
            assertEquals("2026-12-21", nilsState["date"]!!.jsonPrimitive.content)
            assertEquals("1200", nilsState["kcal"]!!.jsonPrimitive.content)
            assertEquals("60.0", nilsState["protein"]!!.jsonPrimitive.content)
            assertEquals("140.1", nilsState["carbs"]!!.jsonPrimitive.content)
            assertEquals("35.0", nilsState["fat"]!!.jsonPrimitive.content)
            val annaState = Json.parseToJsonElement(retained.getValue(HomeAssistant.stateTopic(anna.id))).jsonObject
            assertEquals("0", annaState["kcal"]!!.jsonPrimitive.content)

            val config = Json.parseToJsonElement(retained.getValue(HomeAssistant.configTopic(nils.id, "kcal"))).jsonObject
            assertEquals("kochbuch_${nils.id}_kcal", config["unique_id"]!!.jsonPrimitive.content)
            assertEquals(HomeAssistant.stateTopic(nils.id), config["state_topic"]!!.jsonPrimitive.content)
            assertEquals("Kochbuch Nils", config["device"]!!.jsonObject["name"]!!.jsonPrimitive.content)
            listOf("protein", "carbs", "fat").forEach {
                assertTrue(HomeAssistant.configTopic(anna.id, it) in retained, it)
            }

            val stored = app.homeAssistant.settings()
            assertTrue(stored.lastOk)
            assertTrue(stored.lastSent > 0)

            // Gelöschte Person: Sensoren werden beim nächsten Senden entfernt
            app.auth.deleteUser(anna.id)
            assertTrue(app.homeAssistant.send(day).ok)
            val after = retainedMessages(port)
            assertFalse(HomeAssistant.configTopic(anna.id, "kcal") in after)
            assertTrue(HomeAssistant.configTopic(nils.id, "kcal") in after)
        } finally {
            broker.stopServer()
        }
    }

    @Test
    fun unreachableBrokerIsReported() {
        val port = ServerSocket(0).use { it.localPort }
        app.auth.createUser("Nils", "geheim123", admin = true)
        app.homeAssistant.save(MqttSettings(enabled = true, server = "127.0.0.1:$port"))
        val result = app.homeAssistant.send()
        assertFalse(result.ok)
        assertTrue("nicht erreichbar" in result.message, result.message)
        assertFalse(app.homeAssistant.settings().lastOk)
        assertEquals(result.message, app.homeAssistant.settings().lastMessage)
    }

    @Test
    fun onlyAdminsMayConfigure() = testApplication {
        application { kochbuch(app) }
        val client = createClient { install(ContentNegotiation) { json(apiJson) } }
        val admin = client.post("/api/setup") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("Nils", "geheim123", client = "android"))
        }.body<LoginResponse>().token!!
        client.post("/api/users") {
            bearerAuth(admin)
            contentType(ContentType.Application.Json)
            setBody(NewUser("Anna", "passwort1"))
        }
        val anna = client.post("/api/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("Anna", "passwort1", client = "android"))
        }.body<LoginResponse>().token!!

        assertEquals(HttpStatusCode.Forbidden, client.get("/api/settings/mqtt") { bearerAuth(anna) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.post("/api/settings/mqtt/send") { bearerAuth(anna) }.status)

        val saved = client.put("/api/settings/mqtt") {
            bearerAuth(admin)
            contentType(ContentType.Application.Json)
            setBody(MqttSettings(enabled = true, server = "mqtt://192.168.178.20", username = "u", password = "geheim"))
        }.body<MqttSettings>()
        assertEquals("mqtt://192.168.178.20", saved.server)
        assertEquals("", saved.password)
        assertTrue(saved.hasPassword)

        val bad = client.put("/api/settings/mqtt") {
            bearerAuth(admin)
            contentType(ContentType.Application.Json)
            setBody(MqttSettings(enabled = true, server = "http://ha:8123"))
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)

        // Senden ohne erreichbaren Broker: Antwort 200 mit Fehlermeldung
        val port = ServerSocket(0).use { it.localPort }
        client.put("/api/settings/mqtt") {
            bearerAuth(admin)
            contentType(ContentType.Application.Json)
            setBody(saved.copy(server = "127.0.0.1:$port"))
        }
        val sent = client.post("/api/settings/mqtt/send") { bearerAuth(admin) }
        assertEquals(HttpStatusCode.OK, sent.status)
        assertFalse(sent.body<MqttSendResult>().ok)
    }

    /**
     * Alle gespeicherten (retained) Nachrichten, wie Home Assistant sie beim Verbinden bekäme.
     * (Moquette setzt beim Zustellen das Retain-Flag nicht, daher zählt jede Nachricht nach dem Abonnieren.)
     */
    private fun retainedMessages(port: Int): Map<String, String> {
        val received = ConcurrentHashMap<String, String>()
        val client = MqttClient("tcp://127.0.0.1:$port", "test-" + System.nanoTime(), MemoryPersistence())
        client.connect(MqttConnectOptions().apply { isCleanSession = true })
        client.subscribe("#", 1) { topic, msg -> if (msg.payload.isNotEmpty()) received[topic] = String(msg.payload) }
        Thread.sleep(1000)
        client.disconnect()
        client.close()
        return received
    }
}
