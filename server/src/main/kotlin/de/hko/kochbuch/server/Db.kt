package de.hko.kochbuch.server

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * SQLite-Datenbank mit einer einzigen Verbindung. Zugriffe laufen nacheinander –
 * für einen Haushalt völlig ausreichend und frei von Sperrkonflikten.
 */
class Db(file: File) {
    private val conn: Connection
    private val lock = ReentrantLock()

    init {
        file.parentFile?.mkdirs()
        conn = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
        conn.createStatement().use {
            it.execute("PRAGMA foreign_keys = ON")
            it.execute("PRAGMA journal_mode = WAL")
            it.execute("PRAGMA busy_timeout = 5000")
        }
        migrate()
    }

    /** Führt [block] in einer Transaktion aus. Verschachtelte Aufrufe laufen in der äußeren mit. */
    fun <T> tx(block: Tx.() -> T): T = lock.withLock {
        if (!conn.autoCommit) return Tx(conn).block()
        conn.autoCommit = false
        try {
            val result = Tx(conn).block()
            conn.commit()
            result
        } catch (e: Throwable) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = true
        }
    }

    fun close() = lock.withLock { conn.close() }

    private fun migrate() = tx {
        exec("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        val current = queryOne("SELECT value FROM meta WHERE key = 'schema'") { it.getString(1).toInt() } ?: 0
        MIGRATIONS.drop(current).forEach { statements -> statements.forEach { exec(it) } }
        exec("INSERT OR REPLACE INTO meta (key, value) VALUES ('schema', ?)", MIGRATIONS.size.toString())
    }

    companion object {
        /** Jede Liste ist eine Schema-Version; neue Versionen nur hinten anhängen. */
        private val MIGRATIONS: List<List<String>> = listOf(
            listOf(
                """CREATE TABLE users (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE COLLATE NOCASE,
                    password_hash TEXT NOT NULL,
                    admin INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL)""",
                """CREATE TABLE sessions (
                    token_hash TEXT PRIMARY KEY,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    client TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    last_used INTEGER NOT NULL)""",
                """CREATE TABLE user_settings (
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    key TEXT NOT NULL,
                    value TEXT NOT NULL,
                    PRIMARY KEY (user_id, key))""",
                """CREATE TABLE recipes (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    description TEXT NOT NULL DEFAULT '',
                    servings INTEGER NOT NULL DEFAULT 4,
                    servings_label TEXT NOT NULL DEFAULT 'Portionen',
                    prep_time TEXT NOT NULL DEFAULT '',
                    cook_time TEXT NOT NULL DEFAULT '',
                    total_time TEXT NOT NULL DEFAULT '',
                    ingredients TEXT NOT NULL DEFAULT '[]',
                    steps TEXT NOT NULL DEFAULT '[]',
                    notes TEXT NOT NULL DEFAULT '',
                    source_url TEXT,
                    image_file TEXT,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    kcal REAL, protein REAL, carbs REAL, fat REAL,
                    prefer_stated INTEGER NOT NULL DEFAULT 0)""",
                "CREATE INDEX idx_recipes_source ON recipes(source_url)",
                """CREATE TABLE recipe_favorites (
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    recipe_id TEXT NOT NULL REFERENCES recipes(id) ON DELETE CASCADE,
                    PRIMARY KEY (user_id, recipe_id))""",
                """CREATE TABLE categories (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    position INTEGER NOT NULL DEFAULT 0)""",
                """CREATE TABLE recipe_categories (
                    recipe_id TEXT NOT NULL REFERENCES recipes(id) ON DELETE CASCADE,
                    category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
                    PRIMARY KEY (recipe_id, category_id))""",
                "CREATE INDEX idx_recipe_categories_cat ON recipe_categories(category_id)",
                """CREATE TABLE plan_entries (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    recipe_id TEXT REFERENCES recipes(id) ON DELETE CASCADE,
                    note TEXT NOT NULL DEFAULT '',
                    position INTEGER NOT NULL DEFAULT 0)""",
                """CREATE TABLE shopping_servings (
                    recipe_id TEXT PRIMARY KEY REFERENCES recipes(id) ON DELETE CASCADE,
                    servings INTEGER NOT NULL)""",
                "CREATE TABLE shopping_checked (item_key TEXT PRIMARY KEY)",
                """CREATE TABLE foods (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    brand TEXT NOT NULL DEFAULT '',
                    barcode TEXT,
                    source TEXT NOT NULL,
                    kcal100 REAL NOT NULL,
                    protein100 REAL NOT NULL DEFAULT 0,
                    carbs100 REAL NOT NULL DEFAULT 0,
                    fat100 REAL NOT NULL DEFAULT 0,
                    serving_grams REAL,
                    created_at INTEGER NOT NULL)""",
                "CREATE INDEX idx_foods_barcode ON foods(barcode)",
                """CREATE TABLE food_usage (
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    food_id INTEGER NOT NULL REFERENCES foods(id) ON DELETE CASCADE,
                    last_used INTEGER NOT NULL DEFAULT 0,
                    favorite INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY (user_id, food_id))""",
                """CREATE TABLE log_entries (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    day INTEGER NOT NULL,
                    time INTEGER NOT NULL,
                    name TEXT NOT NULL,
                    amount REAL NOT NULL,
                    amount_unit TEXT NOT NULL,
                    kcal REAL NOT NULL,
                    protein REAL NOT NULL,
                    carbs REAL NOT NULL,
                    fat REAL NOT NULL,
                    food_id INTEGER REFERENCES foods(id) ON DELETE SET NULL,
                    recipe_id TEXT REFERENCES recipes(id) ON DELETE SET NULL)""",
                "CREATE INDEX idx_log_user_day ON log_entries(user_id, day)",
                """CREATE TABLE ingredient_foods (
                    recipe_id TEXT NOT NULL REFERENCES recipes(id) ON DELETE CASCADE,
                    ingredient_key TEXT NOT NULL,
                    food_id INTEGER NOT NULL REFERENCES foods(id) ON DELETE CASCADE,
                    grams_per_unit REAL NOT NULL,
                    PRIMARY KEY (recipe_id, ingredient_key))""",
                "CREATE INDEX idx_ingredient_foods_food ON ingredient_foods(food_id)",
                // Startkategorien wie in der App
                "INSERT INTO categories (name, position) VALUES ('Salat', 0), ('Hauptgericht', 1), ('Süßes', 2), ('Soßen', 3)",
            ),
            // 2: weitere Nährwerte, Nutri-Score, NOVA und ausführliche Angaben von Open Food Facts
            listOf(
                "ALTER TABLE foods ADD COLUMN sat_fat100 REAL",
                "ALTER TABLE foods ADD COLUMN mono_fat100 REAL",
                "ALTER TABLE foods ADD COLUMN poly_fat100 REAL",
                "ALTER TABLE foods ADD COLUMN sugar100 REAL",
                "ALTER TABLE foods ADD COLUMN fiber100 REAL",
                "ALTER TABLE foods ADD COLUMN salt100 REAL",
                "ALTER TABLE foods ADD COLUMN nutriscore TEXT",
                "ALTER TABLE foods ADD COLUMN nova INTEGER",
                "ALTER TABLE foods ADD COLUMN details_json TEXT",
                "ALTER TABLE foods ADD COLUMN details_at INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE log_entries ADD COLUMN sat_fat REAL",
                "ALTER TABLE log_entries ADD COLUMN mono_fat REAL",
                "ALTER TABLE log_entries ADD COLUMN poly_fat REAL",
                "ALTER TABLE log_entries ADD COLUMN sugar REAL",
                "ALTER TABLE log_entries ADD COLUMN fiber REAL",
                "ALTER TABLE log_entries ADD COLUMN salt REAL",
                "ALTER TABLE log_entries ADD COLUMN nutriscore TEXT",
                "ALTER TABLE log_entries ADD COLUMN nova INTEGER",
            ),
            // 3: Schlüssel in der Quelldatenbank (BLS-Code der Grundnahrungsmittel)
            listOf(
                "ALTER TABLE foods ADD COLUMN code TEXT",
                "CREATE INDEX idx_foods_code ON foods(code)",
            ),
            // 4: Einträge, die jemand anderes für einen eingetragen hat
            listOf(
                "ALTER TABLE log_entries ADD COLUMN added_by TEXT",
            ),
        )
    }
}

class Tx(private val conn: Connection) {
    fun exec(sql: String, vararg params: Any?): Int =
        conn.prepareStatement(sql).use { st ->
            bind(st, params)
            st.executeUpdate()
        }

    /** INSERT ausführen und die neue Zeilen-ID zurückgeben. */
    fun insert(sql: String, vararg params: Any?): Long {
        exec(sql, *params)
        return queryOne("SELECT last_insert_rowid()") { it.getLong(1) }!!
    }

    fun <T> query(sql: String, vararg params: Any?, map: (ResultSet) -> T): List<T> =
        conn.prepareStatement(sql).use { st ->
            bind(st, params)
            st.executeQuery().use { rs ->
                val out = ArrayList<T>()
                while (rs.next()) out += map(rs)
                out
            }
        }

    fun <T> queryOne(sql: String, vararg params: Any?, map: (ResultSet) -> T): T? =
        query(sql, *params, map = map).firstOrNull()

    private fun bind(st: PreparedStatement, params: Array<out Any?>) {
        params.forEachIndexed { i, p ->
            val index = i + 1
            when (p) {
                null -> st.setNull(index, Types.NULL)
                is String -> st.setString(index, p)
                is Int -> st.setInt(index, p)
                is Long -> st.setLong(index, p)
                is Double -> st.setDouble(index, p)
                is Boolean -> st.setInt(index, if (p) 1 else 0)
                else -> error("Typ ${p::class} wird nicht unterstützt")
            }
        }
    }
}

fun ResultSet.getDoubleOrNull(column: String): Double? = getDouble(column).let { if (wasNull()) null else it }
fun ResultSet.getLongOrNull(column: String): Long? = getLong(column).let { if (wasNull()) null else it }
fun ResultSet.getBool(column: String): Boolean = getInt(column) != 0
