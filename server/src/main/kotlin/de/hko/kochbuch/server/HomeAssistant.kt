package de.hko.kochbuch.server

import de.hko.kochbuch.api.MqttSendResult
import de.hko.kochbuch.api.MqttSettings
import de.hko.kochbuch.api.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.slf4j.LoggerFactory
import java.net.URI
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Schickt kcal und Makros des Tages für jede Person per MQTT an Home Assistant –
 * jeden Abend um [SEND_TIME] und auf Knopfdruck. Die Sensoren legt Home Assistant über
 * MQTT-Discovery selbst an (ein Gerät „Kochbuch <Name>“ je Person).
 * Die Einstellungen gelten für den ganzen Server und liegen in der Tabelle `meta`.
 */
class HomeAssistant(
    private val db: Db,
    private val auth: Auth,
    private val tracking: TrackingStore,
    private val version: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val log = LoggerFactory.getLogger("HomeAssistant")

    // ---- Einstellungen ----

    fun settings(): MqttSettings {
        val m = meta()
        return MqttSettings(
            enabled = m[KEY_ENABLED] == "1",
            server = m[KEY_SERVER].orEmpty(),
            username = m[KEY_USER].orEmpty(),
            hasPassword = !m[KEY_PASSWORD].isNullOrEmpty(),
            lastSent = m[KEY_LAST_SENT]?.toLongOrNull() ?: 0,
            lastOk = m[KEY_LAST_OK] == "1",
            lastMessage = m[KEY_LAST_MESSAGE].orEmpty(),
        )
    }

    fun save(req: MqttSettings): MqttSettings {
        val server = req.server.trim()
        if (req.enabled && server.isEmpty()) throw BadRequest("Bitte die Adresse des MQTT-Brokers angeben")
        if (server.isNotEmpty()) brokerUri(server)
        val values = mutableMapOf(
            KEY_ENABLED to if (req.enabled) "1" else "0",
            KEY_SERVER to server,
            KEY_USER to req.username.trim(),
        )
        // Leer = Passwort behalten, "-" = löschen
        when (req.password) {
            "-" -> values[KEY_PASSWORD] = ""
            "" -> Unit
            else -> values[KEY_PASSWORD] = req.password
        }
        putMeta(values)
        return settings()
    }

    // ---- Senden ----

    /** Summen von [day] für alle Personen an den Broker schicken. Fehler stehen im Ergebnis. */
    @Synchronized
    fun send(day: LocalDate = LocalDate.now(zone)): MqttSendResult {
        val m = meta()
        val now = System.currentTimeMillis()
        val result = try {
            val server = m[KEY_SERVER].orEmpty()
            if (server.isBlank()) throw MqttSetupException("Keine Adresse für den MQTT-Broker eingestellt")
            val users = auth.users()
            val previous = m[KEY_PUBLISHED].orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet()
            val messages = users.flatMap { messagesFor(it, day) } +
                (previous - users.map { it.id }.toSet()).flatMap { removalFor(it) }
            publish(brokerUri(server), m[KEY_USER].orEmpty(), m[KEY_PASSWORD].orEmpty(), messages)
            putMeta(mapOf(KEY_PUBLISHED to users.joinToString(",") { it.id.toString() }))
            val names = users.joinToString(", ") { it.name }
            MqttSendResult(true, "Gesendet für $names (${day.format(DATE)})", now)
        } catch (e: MqttSetupException) {
            MqttSendResult(false, e.message.orEmpty(), now)
        } catch (e: BadRequest) {
            MqttSendResult(false, e.message.orEmpty(), now)
        } catch (e: MqttException) {
            MqttSendResult(false, describe(e), now).also { log.warn("MQTT-Versand fehlgeschlagen: ${it.message}") }
        }
        putMeta(
            mapOf(
                KEY_LAST_SENT to now.toString(),
                KEY_LAST_OK to if (result.ok) "1" else "0",
                KEY_LAST_MESSAGE to result.message,
            ),
        )
        return result
    }

    /** Jeden Abend um [SEND_TIME] senden, solange der Versand eingeschaltet ist. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        var next = nextRun(ZonedDateTime.now(zone))
        log.info("Home Assistant: nächster Versand ${next.toLocalDateTime()}")
        while (isActive) {
            delay(Duration.between(ZonedDateTime.now(zone), next).toMillis().coerceAtLeast(0))
            if (settings().enabled) {
                val r = runCatching { send(next.toLocalDate()) }
                    .getOrElse { MqttSendResult(false, it.message ?: it.javaClass.simpleName, System.currentTimeMillis()) }
                if (r.ok) log.info("Home Assistant: ${r.message}") else log.warn("Home Assistant: ${r.message}")
            }
            // Mindestens eine Minute weiter, damit ein zu früh beendetes delay nicht doppelt sendet
            val after = next.plusMinutes(1)
            next = nextRun(ZonedDateTime.now(zone).let { if (it.isAfter(after)) it else after })
        }
    }

    private fun messagesFor(user: User, day: LocalDate): List<Message> {
        val epochDay = day.toEpochDay()
        val total = tracking.totals(user.id, epochDay, epochDay).firstOrNull()
        val state = buildJsonObject {
            put("date", day.toString())
            put("kcal", (total?.kcal ?: 0.0).roundToInt())
            put("protein", round1(total?.protein ?: 0.0))
            put("carbs", round1(total?.carbs ?: 0.0))
            put("fat", round1(total?.fat ?: 0.0))
            put("goal_kcal", tracking.goal(user.id).kcal)
        }
        return SENSORS.map { s -> Message(configTopic(user.id, s.key), sensorConfig(user, s).toString()) } +
            Message(stateTopic(user.id), state.toString())
    }

    /** Sensoren einer gelöschten Person aus Home Assistant entfernen (leere, gespeicherte Nachricht). */
    private fun removalFor(userId: Long): List<Message> =
        SENSORS.map { Message(configTopic(userId, it.key), "") } + Message(stateTopic(userId), "")

    private fun sensorConfig(user: User, s: Sensor): JsonObject = buildJsonObject {
        put("name", s.name)
        put("unique_id", "kochbuch_${user.id}_${s.key}")
        put("state_topic", stateTopic(user.id))
        put("value_template", "{{ value_json.${s.key} }}")
        put("unit_of_measurement", s.unit)
        put("state_class", "measurement")
        put("suggested_display_precision", 0)
        put("icon", s.icon)
        // Datum und Tagesziel als Attribute am Kalorien-Sensor
        if (s.key == "kcal") put("json_attributes_topic", stateTopic(user.id))
        put(
            "device",
            buildJsonObject {
                put("identifiers", buildJsonArray { add("kochbuch_${user.id}") })
                put("name", "Kochbuch ${user.name}")
                put("manufacturer", "Kochbuch")
                put("model", "Ernährungstagebuch")
                put("sw_version", version)
            },
        )
        put("origin", buildJsonObject { put("name", "Kochbuch"); put("sw", version) })
    }

    private fun publish(uri: String, username: String, password: String, messages: List<Message>) {
        val client = MqttClient(uri, "kochbuch-" + UUID.randomUUID().toString().take(8), MemoryPersistence())
        try {
            client.timeToWait = TIMEOUT_SECONDS * 1000L
            val options = MqttConnectOptions().apply {
                isCleanSession = true
                connectionTimeout = TIMEOUT_SECONDS
                isAutomaticReconnect = false
                if (username.isNotEmpty()) {
                    userName = username
                    this.password = password.toCharArray()
                }
            }
            client.connect(options)
            messages.forEach { client.publish(it.topic, it.payload.toByteArray(), 1, true) }
            client.disconnect()
        } finally {
            runCatching { if (client.isConnected) client.disconnectForcibly(1000, 1000) }
            runCatching { client.close() }
        }
    }

    private fun describe(e: MqttException): String = when (e.reasonCode.toShort()) {
        MqttException.REASON_CODE_FAILED_AUTHENTICATION, MqttException.REASON_CODE_NOT_AUTHORIZED ->
            "Der Broker hat die Anmeldung abgelehnt – Benutzername oder Passwort prüfen"
        MqttException.REASON_CODE_SERVER_CONNECT_ERROR ->
            "Broker nicht erreichbar" + (e.cause?.message?.let { " ($it)" } ?: "")
        MqttException.REASON_CODE_CLIENT_TIMEOUT -> "Der Broker antwortet nicht (Zeitüberschreitung)"
        else -> "MQTT-Fehler: " + (e.cause?.message ?: e.message ?: e.reasonCode.toString())
    }

    // ---- Ablage in meta ----

    private fun meta(): Map<String, String> = db.tx {
        query("SELECT key, value FROM meta WHERE key LIKE 'mqtt_%'") { it.getString(1) to it.getString(2) }.toMap()
    }

    private fun putMeta(values: Map<String, String>) = db.tx {
        values.forEach { (k, v) -> exec("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)", k, v) }
    }

    private class Message(val topic: String, val payload: String)
    private class MqttSetupException(message: String) : RuntimeException(message)
    private class Sensor(val key: String, val name: String, val unit: String, val icon: String)

    companion object {
        /** Täglicher Versand (Zeitzone des Servers, im Container TZ=Europe/Berlin) */
        val SEND_TIME: LocalTime = LocalTime.of(23, 30)

        const val DISCOVERY_PREFIX = "homeassistant"
        const val BASE_TOPIC = "kochbuch"
        private const val TIMEOUT_SECONDS = 10

        private const val KEY_ENABLED = "mqtt_enabled"
        private const val KEY_SERVER = "mqtt_server"
        private const val KEY_USER = "mqtt_user"
        private const val KEY_PASSWORD = "mqtt_password"
        private const val KEY_LAST_SENT = "mqtt_last_sent"
        private const val KEY_LAST_OK = "mqtt_last_ok"
        private const val KEY_LAST_MESSAGE = "mqtt_last_message"
        /** IDs der Personen, deren Sensoren zuletzt angelegt wurden */
        private const val KEY_PUBLISHED = "mqtt_published"

        private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")

        private val SENSORS = listOf(
            Sensor("kcal", "Kalorien", "kcal", "mdi:fire"),
            Sensor("protein", "Eiweiß", "g", "mdi:food-drumstick"),
            Sensor("carbs", "Kohlenhydrate", "g", "mdi:bread-slice"),
            Sensor("fat", "Fett", "g", "mdi:water"),
        )

        fun stateTopic(userId: Long) = "$BASE_TOPIC/person_$userId/state"
        fun configTopic(userId: Long, key: String) = "$DISCOVERY_PREFIX/sensor/kochbuch_$userId/$key/config"

        /** Nächster Versandzeitpunkt nach [now]. */
        fun nextRun(now: ZonedDateTime): ZonedDateTime {
            val today = now.toLocalDate().atTime(SEND_TIME).atZone(now.zone)
            return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(SEND_TIME).atZone(now.zone)
        }

        /**
         * Eingabe in eine Paho-Adresse umwandeln:
         * "192.168.1.5" → "tcp://192.168.1.5:1883", "mqtts://ha.local" → "ssl://ha.local:8883".
         */
        fun brokerUri(input: String): String {
            val s = input.trim().trimEnd('/')
            val match = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://(.*)$").find(s)
            val (scheme, rest) = if (match != null) {
                val tls = when (match.groupValues[1].lowercase()) {
                    "mqtt", "tcp" -> false
                    "mqtts", "ssl", "tls" -> true
                    else -> throw BadRequest("Bitte eine MQTT-Adresse angeben (mqtt:// oder mqtts://), z. B. 192.168.178.20:1883")
                }
                (if (tls) "ssl" else "tcp") to match.groupValues[2]
            } else {
                "tcp" to s
            }
            val uri = runCatching { URI("x://$rest") }.getOrNull()
            val host = uri?.host
            if (host.isNullOrEmpty() || !uri.path.isNullOrEmpty() || uri.query != null) {
                throw BadRequest("Ungültige Broker-Adresse „$input“ – z. B. 192.168.178.20 oder 192.168.178.20:1883")
            }
            val port = if (uri.port == -1) (if (scheme == "ssl") 8883 else 1883) else uri.port
            return "$scheme://$host:$port"
        }

        private fun round1(v: Double) = (v * 10).roundToInt() / 10.0
    }
}
