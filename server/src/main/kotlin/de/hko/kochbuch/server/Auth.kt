package de.hko.kochbuch.server

import de.hko.kochbuch.api.User
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Passwörter (PBKDF2) und Anmelde-Sitzungen. */
class Auth(private val db: Db) {
    private val random = SecureRandom()

    /** Fehlversuche je Name: Zeitpunkt, ab dem wieder probiert werden darf. */
    private val failures = ConcurrentHashMap<String, Pair<Int, Long>>()

    fun needsSetup(): Boolean = db.tx { queryOne("SELECT COUNT(*) FROM users") { it.getInt(1) } == 0 }

    fun createUser(name: String, password: String, admin: Boolean): User {
        val clean = name.trim()
        if (clean.isEmpty() || clean.length > 40) throw BadRequest("Bitte einen Namen (bis 40 Zeichen) angeben")
        checkPassword(password)
        return db.tx {
            if (queryOne("SELECT id FROM users WHERE name = ?", clean) { it.getLong(1) } != null) {
                throw BadRequest("Den Namen „$clean“ gibt es schon")
            }
            val id = insert(
                "INSERT INTO users (name, password_hash, admin, created_at) VALUES (?, ?, ?, ?)",
                clean, hash(password), admin, System.currentTimeMillis(),
            )
            User(id, clean, admin)
        }
    }

    fun users(): List<User> = db.tx {
        query("SELECT id, name, admin FROM users ORDER BY name COLLATE NOCASE") {
            User(it.getLong("id"), it.getString("name"), it.getBool("admin"))
        }
    }

    fun deleteUser(id: Long) = db.tx {
        val admins = queryOne("SELECT COUNT(*) FROM users WHERE admin = 1 AND id <> ?", id) { it.getInt(1) } ?: 0
        if (admins == 0) throw BadRequest("Der letzte Admin kann nicht gelöscht werden")
        exec("DELETE FROM users WHERE id = ?", id)
    }

    fun setPassword(userId: Long, password: String) {
        checkPassword(password)
        db.tx {
            exec("UPDATE users SET password_hash = ? WHERE id = ?", hash(password), userId)
            exec("DELETE FROM sessions WHERE user_id = ?", userId)
        }
    }

    fun verifyPassword(userId: Long, password: String): Boolean {
        val stored = db.tx { queryOne("SELECT password_hash FROM users WHERE id = ?", userId) { it.getString(1) } }
        return stored != null && verify(password, stored)
    }

    /** Prüft Name und Passwort; gibt bei Erfolg den Nutzer zurück. */
    fun login(name: String, password: String): User {
        val key = name.trim().lowercase()
        val now = System.currentTimeMillis()
        failures[key]?.let { (_, until) ->
            if (until > now) throw TooManyRequests("Zu viele Fehlversuche – bitte ${(until - now) / 1000 + 1} s warten")
        }
        val row = db.tx {
            queryOne("SELECT id, name, admin, password_hash FROM users WHERE name = ?", name.trim()) {
                User(it.getLong("id"), it.getString("name"), it.getBool("admin")) to it.getString("password_hash")
            }
        }
        if (row == null || !verify(password, row.second)) {
            val count = (failures[key]?.first ?: 0) + 1
            // Ab dem 5. Fehlversuch wachsende Wartezeit
            val wait = if (count >= 5) minOf(300_000L, 15_000L * (count - 4)) else 0L
            failures[key] = count to now + wait
            throw Unauthorized("Name oder Passwort falsch")
        }
        failures.remove(key)
        return row.first
    }

    /** Neue Sitzung; der Token wird nur gehasht gespeichert. */
    fun createSession(userId: Long, client: String): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val now = System.currentTimeMillis()
        db.tx {
            exec(
                "INSERT INTO sessions (token_hash, user_id, client, created_at, last_used) VALUES (?, ?, ?, ?, ?)",
                sha256(token), userId, client, now, now,
            )
        }
        return token
    }

    fun userForToken(token: String): User? {
        val hash = sha256(token)
        val now = System.currentTimeMillis()
        return db.tx {
            val user = queryOne(
                "SELECT u.id, u.name, u.admin, s.last_used FROM sessions s JOIN users u ON u.id = s.user_id " +
                    "WHERE s.token_hash = ?",
                hash,
            ) { User(it.getLong("id"), it.getString("name"), it.getBool("admin")) to it.getLong("last_used") }
                ?: return@tx null
            if (now - user.second > SESSION_MAX_IDLE) {
                exec("DELETE FROM sessions WHERE token_hash = ?", hash)
                return@tx null
            }
            // Nicht bei jeder Anfrage schreiben
            if (now - user.second > 3_600_000L) exec("UPDATE sessions SET last_used = ? WHERE token_hash = ?", now, hash)
            user.first
        }
    }

    fun deleteSession(token: String) = db.tx { exec("DELETE FROM sessions WHERE token_hash = ?", sha256(token)) }

    private fun checkPassword(password: String) {
        if (password.length < 8) throw BadRequest("Das Passwort muss mindestens 8 Zeichen haben")
    }

    private fun hash(password: String): String {
        val salt = ByteArray(16).also(random::nextBytes)
        val derived = pbkdf2(password, salt, ITERATIONS)
        val enc = Base64.getEncoder()
        return "pbkdf2-sha256\$$ITERATIONS\$${enc.encodeToString(salt)}\$${enc.encodeToString(derived)}"
    }

    private fun verify(password: String, stored: String): Boolean {
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2-sha256") return false
        val dec = Base64.getDecoder()
        val expected = dec.decode(parts[3])
        val actual = pbkdf2(password, dec.decode(parts[2]), parts[1].toInt())
        return MessageDigest.isEqual(expected, actual)
    }

    private fun pbkdf2(password: String, salt: ByteArray, iterations: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256))
            .encoded

    companion object {
        private const val ITERATIONS = 210_000

        /** Sitzungen verfallen nach 90 Tagen ohne Nutzung. */
        const val SESSION_MAX_IDLE = 90L * 24 * 3_600_000

        fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

class BadRequest(message: String) : RuntimeException(message)
class Unauthorized(message: String = "Bitte anmelden") : RuntimeException(message)
class Forbidden(message: String = "Keine Berechtigung") : RuntimeException(message)
class NotFound(message: String = "Nicht gefunden") : RuntimeException(message)
class Conflict(message: String) : RuntimeException(message)
class TooManyRequests(message: String) : RuntimeException(message)
